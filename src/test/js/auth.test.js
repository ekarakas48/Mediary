const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");
const vm = require("node:vm");

const script = readFileSync(path.join(__dirname, "../../main/resources/static/js/auth.js"), "utf8");

function element() {
    const classes = new Set();
    return {
        handlers: {},
        classList: {
            add: name => classes.add(name),
            remove: name => classes.delete(name),
            toggle: (name, active) => active ? classes.add(name) : classes.delete(name),
            contains: name => classes.has(name)
        },
        addEventListener(name, callback) { this.handlers[name] = callback; },
        setAttribute() {},
        replaceChildren(...children) { this.children = children; }
    };
}

function page(mode, respond) {
    const destinations = [];
    const calls = [];
    const pending = [];
    const nav = element();
    nav.closest = () => ({ querySelector: () => null });
    nav.children = [{ href: "/login" }, { href: "/register" }];
    const message = element();
    const button = element();
    const form = mode ? element() : null;
    if (form) {
        form.dataset = { authForm: mode, csrfHeader: "X-CSRF-TOKEN", csrfToken: "test-token" };
        form.elements = { username: { value: "reader" }, email: { value: "reader@example.test" },
            password: { value: "fixture-password" } };
        form.querySelector = selector => selector.startsWith("button") ? button : message;
    }

    const window = {
        location: {
            assign: url => destinations.push(["assign", url]),
            replace: url => destinations.push(["replace", url])
        },
        setTimeout: callback => pending.push(callback)
    };
    vm.runInNewContext(script, {
        window,
        document: {
            querySelector: () => form, getElementById: () => nav, createElement: element
        },
        fetch: async (url, options) => {
            calls.push([url, options]);
            return respond(url, options);
        }
    });

    return { window, calls, nav, message, form, destinations, pending,
        submit: () => form.handlers.submit({ preventDefault() {} }) };
}

test("registration shows success and redirects to login without creating a session", async () => {
    const browser = page("register", url => ({ status: url.endsWith("/me") ? 401 : 201, ok: false }));
    await browser.submit();
    assert.match(browser.message.textContent, /Account created/);
    assert.ok(browser.message.classList.contains("alert-success"));
    assert.equal(browser.form.elements.password.value, "");
    assert.deepEqual(browser.destinations, []);
    browser.pending[0]();
    assert.deepEqual(browser.destinations, [["replace", "/login?registered"]]);
    assert.deepEqual(browser.calls.map(([url]) => url), ["/api/auth/me", "/api/auth/register"]);
    assert.equal(browser.calls[1][1].headers["X-CSRF-TOKEN"], "test-token");
});

test("login redirects to the catalog, and an incorrect password leaves the user on the form", async () => {
    const successful = page("login", url => ({ status: url.endsWith("/me") ? 401 : 200, ok: false }));
    await successful.submit();
    assert.deepEqual(successful.destinations, [["assign", "/"]]);

    const rejected = page("login", () => ({ status: 401, ok: false }));
    await rejected.submit();
    assert.match(rejected.message.textContent, /Incorrect username or password/);
    assert.deepEqual(rejected.destinations, []);
});

test("registration errors are specific and server details stay off the page", async () => {
    for (const [status, error, expected] of [
        [400, "Invalid email address", "Enter a valid email address."],
        [400, "Username must be 3-50 characters and contain only letters, numbers or underscores",
            "Username must contain 3–50 letters, numbers, or underscores."],
        [400, "Password must be between 8 and 72 characters", "Password must contain 8–72 characters."],
        [409, "duplicate-key details", "That username or email address is already in use."],
        [500, "database exception details", "Unable to create your account right now. Please try again."]
    ]) {
        const browser = page("register", url => ({ ok: false, status: url.endsWith("/me") ? 401 : status,
            json: async () => ({ error }) }));
        await browser.submit();
        assert.equal(browser.message.textContent, expected);
        assert.deepEqual(browser.destinations, []);
    }
});

test("navigation respects the session role and signs out with CSRF before redirecting", async () => {
    for (const role of [null, "Standard", "Admin"]) {
        const browser = page(null, url => url.endsWith("/me")
            ? { ok: Boolean(role), json: async () => ({ username: "reader", role }) }
            : { status: 204 });
        await browser.window.MediaryAuth.loadNav(browser.nav, { "X-CSRF-TOKEN": "test-token" });
        assert.deepEqual(browser.nav.children.filter(child => child.href).map(child => child.href),
            role === null ? ["/login", "/register"] : [
                "/", "/library", "/lists", ...(role === "Admin" ? ["/admin/media"] : [])
            ]);
        if (role) {
            await browser.nav.children.find(child => child.textContent === "Sign out").handlers.click();
            assert.deepEqual(browser.destinations, [["assign", "/"]]);
            assert.equal(browser.calls[1][0], "/api/auth/logout");
            assert.equal(browser.calls[1][1].headers["X-CSRF-TOKEN"], "test-token");
        }
    }
});
