window.MediaryReviews = (() => {
    const statuses = {
        Finished: "Finished",
        In_Progress: "In Progress",
        Plan_to_Watch: "Plan to Watch",
        Plan_to_Read: "Plan to Read"
    };

    async function request(url, options = {}) {
        const response = await fetch(url, { credentials: "same-origin", ...options });
        if (response.status === 204) return null;
        const body = await response.json().catch(() => null);
        if (!response.ok) {
            const error = new Error(body?.message || "The request could not be completed. Please try again.");
            error.status = response.status;
            throw error;
        }
        return body;
    }

    function library(status = "") {
        return request("/api/library" + (status ? "?status=" + encodeURIComponent(status) : ""));
    }

    function editor(root, csrf, onChange) {
        const field = name => root.querySelector("[data-review-" + name + "]");
        const form = field("form");
        const view = field("view");
        const fields = field("fields");
        const status = form.elements.status;
        const ratingGroup = field("rating");
        const ratingOptions = Array.from(ratingGroup.querySelectorAll('input[name="rating"]'));
        const ratingValue = field("rating-value");
        const reviewText = form.elements.review_text;
        const heading = field("heading");
        const guest = field("guest");
        const message = field("message");
        const save = field("save");
        const savedStatus = field("saved-status");
        const savedText = field("saved-text");
        const savedRating = field("saved-rating");
        const savedStars = Array.from(field("saved-stars").children);
        const edit = field("edit");
        const remove = field("delete");
        const cancel = field("cancel");
        let version = 0;
        let item;
        let entry;
        let inLibrary;
        let mode;
        let busy = false;
        let noticeTimer;

        function notice(text, isError = false) {
            window.clearTimeout(noticeTimer);
            message.textContent = text;
            message.classList.toggle("d-none", !text);
            message.toggleAttribute("data-error", isError);
            message.removeAttribute("data-success");
        }

        function success(text) {
            notice(text);
            message.setAttribute("data-success", "");
            noticeTimer = window.setTimeout(() => notice(""), 3000);
        }

        function setBusy(value) {
            busy = value;
            fields.disabled = value;
            edit.disabled = value;
            remove.disabled = value;
        }

        function setMode(next) {
            mode = next;
            form.classList.toggle("d-none", next !== "edit" && next !== "create");
            view.classList.toggle("d-none", next !== "view");
            guest.classList.toggle("d-none", next !== "guest");
        }

        function hide() {
            version++;
            item = null;
            notice("");
            root.classList.add("d-none");
        }

        function selectedRating() {
            const index = ratingOptions.findIndex(option => option.checked);
            return index < 0 ? null : index + 1;
        }

        function formatRating(rating) {
            return rating == null ? "No rating" : rating + "/10";
        }

        function showRating() {
            ratingValue.textContent = formatRating(selectedRating());
        }

        function setRating(value) {
            ratingOptions.forEach((option, index) => { option.checked = index + 1 === value; });
            showRating();
        }

        function showForm() {
            const planned = item.media_type === "Book" ? "Plan_to_Read" : "Plan_to_Watch";
            status.replaceChildren(...["Finished", "In_Progress", planned].map(value =>
                new Option(statuses[value], value)));
            status.value = entry?.status || "Finished";
            setRating(entry?.rating ?? null);
            reviewText.value = entry?.review_text ?? "";
            save.textContent = entry ? "Save Changes" : "Add to Library";
            cancel.classList.toggle("d-none", !entry);
            setMode(entry ? "edit" : "create");
        }

        function showEntry() {
            if (!entry) {
                showForm();
                return;
            }
            savedStatus.textContent = statuses[entry.status];
            savedText.textContent = entry.review_text?.trim() ? entry.review_text : "No review text";
            savedRating.textContent = formatRating(entry.rating);
            savedStars.forEach((star, index) => star.classList.toggle("is-filled", index < (entry.rating ?? 0)));
            setMode("view");
        }

        async function show(media, existing) {
            const current = ++version;
            item = media;
            entry = existing ?? null;
            inLibrary = existing !== undefined;
            heading.textContent = inLibrary ? media.title : "Your Library Entry";
            root.classList.remove("d-none");
            setMode("loading");
            setBusy(false);
            notice("");

            if (inLibrary) {
                showEntry();
                edit.focus();
                return;
            }

            notice("Loading your entry…");
            try {
                const records = await library();
                if (current !== version) return;
                entry = records.find(record => record.media_id === media.media_id) || null;
                notice("");
                showEntry();
            } catch (error) {
                if (current !== version) return;
                if (error.status === 401) {
                    notice("");
                    setMode("guest");
                } else {
                    notice("Unable to load your entry. Refresh the page to try again.", true);
                }
            }
        }

        async function mutate(deleting) {
            if (!item || busy || (deleting ? mode !== "view" : mode !== "create" && mode !== "edit")) return;
            if (deleting && !window.confirm("Delete this library entry, including its rating and review?")) return;

            const current = version;
            const media = item;
            const url = entry ? "/api/reviews/" + encodeURIComponent(entry.review_id) : "/api/reviews";
            const method = deleting ? "DELETE" : entry ? "PUT" : "POST";
            const headers = { ...csrf };
            const options = { method, headers };
            if (!deleting) {
                headers["Content-Type"] = "application/json";
                options.body = JSON.stringify({
                    ...(entry ? {} : { media_id: media.media_id }),
                    status: status.value,
                    rating: selectedRating(),
                    review_text: reviewText.value || null
                });
            }

            setBusy(true);
            notice("");
            let changed = false;
            try {
                const saved = await request(url, options);
                if (current !== version) return;
                entry = saved;
                changed = true;
                showEntry();
                success(deleting ? "Entry deleted." : "Entry saved.");
                await onChange(media);
            } catch (error) {
                if (current !== version) return;
                if (changed) {
                    notice(error.message, true);
                } else if (error.status === 401) {
                    setMode("guest");
                    notice("Your session expired.");
                } else if (!inLibrary && (error.status === 409 || (entry && error.status === 404))) {
                    await show(media);
                    if (item === media && (mode === "view" || mode === "create")) {
                        notice("Your entry changed elsewhere. The latest version is shown.", true);
                    }
                } else {
                    notice(error.message, true);
                }
            } finally {
                if (current === version) {
                    setBusy(false);
                    if (changed) (mode === "view" ? edit : status).focus();
                }
            }
        }

        form.addEventListener("submit", event => {
            event.preventDefault();
            return mutate(false);
        });
        ratingGroup.addEventListener("change", showRating);
        field("rating-clear").addEventListener("click", () => setRating(null));
        remove.addEventListener("click", () => mutate(true));
        edit.addEventListener("click", () => {
            if (mode !== "view" || busy) return;
            notice("");
            showForm();
            status.focus();
        });
        cancel.addEventListener("click", () => {
            if (mode !== "edit" || busy) return;
            notice("");
            showEntry();
            edit.focus();
        });

        return { show, hide };
    }

    return { editor, library, statuses };
})();
