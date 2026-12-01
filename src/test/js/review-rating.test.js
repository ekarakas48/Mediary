const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");
const vm = require("node:vm");

const script = readFileSync(path.join(__dirname, "../../main/resources/static/js/reviews.js"), "utf8");
const existing = { review_id: 7, media_id: 3, status: "In_Progress", rating: 10, review_text: "Saved review" };

function editorFixture(records = []) {
    const element = () => {
        const classes = new Set();
        const handlers = new Map();
        return {
            classList: {
                add: name => classes.add(name),
                remove: name => classes.delete(name),
                toggle: (name, value) => value ? classes.add(name) : classes.delete(name),
                contains: name => classes.has(name)
            },
            toggleAttribute() {}, setAttribute() {}, removeAttribute() {}, focus() {}, replaceChildren() {},
            addEventListener: (event, handler) => handlers.set(event, handler),
            fire: (event, value) => handlers.get(event)(value)
        };
    };
    const controls = Object.fromEntries([
        "form", "view", "fields", "heading", "guest", "message", "save", "edit", "delete", "cancel",
        "rating", "rating-value", "rating-clear", "saved-status", "saved-rating", "saved-text", "saved-stars"
    ].map(name => [name, element()]));
    const options = Array.from({ length: 10 }, () => ({ checked: false }));
    const stars = Array.from({ length: 10 }, element);
    controls["saved-stars"].children = stars;
    controls.rating.querySelectorAll = () => options;
    controls.form.elements = { status: element(), review_text: element() };

    const media = { media_id: 3, media_type: "Book", title: "Dune" };
    const requests = [];
    const refreshes = [];
    const fixture = { confirmDelete: false, expireNotice: null };
    const window = {
        confirm: () => fixture.confirmDelete,
        clearTimeout() {},
        setTimeout: callback => { fixture.expireNotice = callback; }
    };
    vm.runInNewContext(script, {
        window,
        Option: class {},
        fetch: async (url, options) => {
            if (url === "/api/library") return { status: 200, ok: true, json: async () => records };
            const body = options.body ? JSON.parse(options.body) : undefined;
            requests.push({ url, method: options.method, body });
            if (options.method === "DELETE") return { status: 204 };
            return { status: 200, ok: true, json: async () => ({ ...body, review_id: 7 }) };
        }
    });
    const root = element();
    root.querySelector = selector => controls[selector.slice(13, -1)];
    const editor = window.MediaryReviews.editor(root, {}, item => refreshes.push(item));

    return Object.assign(fixture, {
        editor, media, options, requests, controls, refreshes, stars,
        visible: name => !controls[name].classList.contains("d-none"),
        click: name => controls[name].fire("click"),
        select: score => {
            options.forEach((option, index) => { option.checked = index + 1 === score; });
            controls.rating.fire("change");
        },
        save: () => controls.form.fire("submit", { preventDefault() {} })
    });
}

test("creating with a rating returns to read-only view, announces success and refreshes the title", async () => {
    const fixture = editorFixture();
    await fixture.editor.show(fixture.media);
    assert.equal(fixture.controls.save.textContent, "Add to Library");
    assert.equal(fixture.visible("view"), false);
    fixture.select(9);
    assert.equal(fixture.controls["rating-value"].textContent, "9/10");
    await fixture.save();

    assert.equal(fixture.requests[0].method, "POST");
    assert.equal(fixture.requests[0].body.rating, 9);
    assert.ok(fixture.visible("view"));
    assert.equal(fixture.visible("form"), false);
    assert.equal(fixture.controls["saved-rating"].textContent, "9/10");
    assert.equal(fixture.stars.filter(star => star.classList.contains("is-filled")).length, 9);
    assert.equal(fixture.controls.message.textContent, "Entry saved.");
    assert.deepEqual(fixture.refreshes, [fixture.media]);
    fixture.expireNotice();
    assert.equal(fixture.visible("message"), false);
});

test("an existing entry opens read-only and cancel discards all draft changes", async () => {
    const fixture = editorFixture([existing]);
    await fixture.editor.show(fixture.media);
    assert.equal(fixture.visible("form"), false);
    assert.equal(fixture.controls["saved-status"].textContent, "In Progress");
    assert.equal(fixture.controls["saved-text"].textContent, "Saved review");

    fixture.click("edit");
    assert.ok(fixture.visible("form"));
    assert.equal(fixture.visible("view"), false);
    const { status, review_text } = fixture.controls.form.elements;
    assert.equal(status.value, "In_Progress");
    assert.equal(review_text.value, "Saved review");
    assert.equal(fixture.options[9].checked, true);

    status.value = "Finished";
    review_text.value = "Draft review";
    fixture.select(1);
    fixture.click("cancel");
    assert.ok(fixture.visible("view"));
    assert.equal(fixture.visible("form"), false);
    assert.equal(fixture.controls["saved-status"].textContent, "In Progress");
    assert.equal(fixture.controls["saved-text"].textContent, "Saved review");

    fixture.click("edit");
    assert.equal(status.value, "In_Progress");
    assert.equal(review_text.value, "Saved review");
    assert.equal(fixture.options[9].checked, true);
    assert.deepEqual(fixture.requests, []);
});

test("clearing a library entry's rating saves null and returns to read-only view", async () => {
    const fixture = editorFixture();
    await fixture.editor.show(fixture.media, existing);
    assert.equal(fixture.visible("form"), false);
    fixture.click("edit");
    assert.equal(fixture.controls["rating-value"].textContent, "10/10");
    fixture.click("rating-clear");
    assert.equal(fixture.controls["rating-value"].textContent, "No rating");
    await fixture.save();

    assert.equal(fixture.requests[0].method, "PUT");
    assert.equal(fixture.requests[0].url, "/api/reviews/7");
    assert.equal(fixture.requests[0].body.rating, null);
    assert.equal(fixture.visible("form"), false);
    assert.ok(fixture.visible("view"));
    assert.equal(fixture.controls["saved-rating"].textContent, "No rating");
    assert.ok(fixture.stars.every(star => !star.classList.contains("is-filled")));
    assert.equal(fixture.controls.message.textContent, "Entry saved.");
});

test("deletion requires confirmation and restores the Add to Library state", async () => {
    const fixture = editorFixture();
    await fixture.editor.show(fixture.media, existing);
    await fixture.click("delete");
    assert.deepEqual(fixture.requests, []);
    assert.ok(fixture.visible("view"));

    fixture.confirmDelete = true;
    await fixture.click("delete");
    assert.equal(fixture.requests[0].method, "DELETE");
    assert.equal(fixture.requests[0].url, "/api/reviews/7");
    assert.ok(fixture.visible("form"));
    assert.equal(fixture.visible("view"), false);
    assert.equal(fixture.visible("cancel"), false);
    assert.equal(fixture.controls.save.textContent, "Add to Library");
    assert.equal(fixture.controls["rating-value"].textContent, "No rating");
    assert.equal(fixture.controls.form.elements.review_text.value, "");
    assert.equal(fixture.controls.message.textContent, "Entry deleted.");
    assert.deepEqual(fixture.refreshes, [fixture.media]);
});
