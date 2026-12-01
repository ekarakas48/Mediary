window.MediaryAuth = (() => {
    const registrationErrors = new Map([
        ["Missing required fields", "Enter a username, email address, and password."],
        ["Username must be 3-50 characters and contain only letters, numbers or underscores",
            "Username must contain 3–50 letters, numbers, or underscores."],
        ["Invalid email address", "Enter a valid email address."],
        ["Password must be between 8 and 72 characters", "Password must contain 8–72 characters."]
    ]);

    function showMessage(element, text, success = false) {
        element.textContent = text;
        element.classList.toggle("alert-success", success);
        element.classList.toggle("alert-danger", !success);
        element.classList.remove("d-none");
    }

    async function authError(response, registering) {
        if (response.status === 403) return "Refresh this page and try again.";
        if (registering && response.status === 409) return "That username or email address is already in use.";
        if (!registering && response.status === 401) return "Incorrect username or password.";
        if (response.status === 400) {
            if (!registering) return "Enter your username and password.";
            const body = await response.json().catch(() => null);
            return registrationErrors.get(body?.error) || "Check your username, email address, and password.";
        }
        return registering ? "Unable to create your account right now. Please try again."
            : "Unable to sign in right now. Please try again.";
    }

    function bindForm(form) {
        const registering = form.dataset.authForm === "register";
        const csrf = { [form.dataset.csrfHeader]: form.dataset.csrfToken };
        const button = form.querySelector("button[type=submit]");
        const message = form.querySelector("[data-auth-message]");

        form.addEventListener("submit", async event => {
            event.preventDefault();
            if (button.disabled) return;
            button.disabled = true;
            message.classList.add("d-none");

            const body = {
                username: form.elements.username.value.trim(),
                password: form.elements.password.value
            };
            if (registering) body.email = form.elements.email.value.trim();

            let navigating = false;
            try {
                const response = await fetch(registering ? "/api/auth/register" : "/api/auth/login", {
                    method: "POST",
                    credentials: "same-origin",
                    headers: { "Content-Type": "application/json", ...csrf },
                    body: JSON.stringify(body)
                });
                if (response.status !== (registering ? 201 : 200)) {
                    showMessage(message, await authError(response, registering));
                    return;
                }

                form.elements.password.value = "";
                navigating = true;
                if (registering) {
                    showMessage(message, "Account created. Redirecting you to sign in…", true);
                    window.setTimeout(() => window.location.replace("/login?registered"), 700);
                } else {
                    window.location.assign("/");
                }
            } catch (_) {
                showMessage(message, "Unable to connect to Mediary. Please try again.");
            } finally {
                if (!navigating) button.disabled = false;
            }
        });
        return csrf;
    }

    async function loadNav(nav, csrf) {
        try {
            const response = await fetch("/api/auth/me", { credentials: "same-origin" });
            if (!response.ok) return;
            const user = await response.json();

            const chip = document.createElement("span");
            chip.className = "user-chip";
            chip.textContent = user.username + " · " + user.role;

            const logout = document.createElement("button");
            logout.type = "button";
            logout.className = "btn-pill-ghost";
            logout.textContent = "Sign out";
            const error = document.createElement("span");
            error.className = "small text-danger d-none";
            error.setAttribute("role", "alert");
            logout.addEventListener("click", async () => {
                if (logout.disabled) return;
                logout.disabled = true;
                error.classList.add("d-none");
                try {
                    const result = await fetch("/api/auth/logout", {
                        method: "POST", credentials: "same-origin", headers: csrf
                    });
                    if (result.status !== 204) throw new Error();
                    window.location.assign("/");
                } catch (_) {
                    error.textContent = "Unable to sign out. Refresh the page and try again.";
                    error.classList.remove("d-none");
                    logout.disabled = false;
                }
            });

            const links = [];
            const addLink = (href, label, className = "btn-pill-ghost") => {
                if (nav.closest("nav").querySelector('a[href="' + href + '"]:not(.brand-mark)')) return;
                const link = document.createElement("a");
                link.href = href;
                link.className = className;
                link.textContent = label;
                links.push(link);
            };
            addLink("/", "Catalog");
            addLink("/library", "My Library");
            addLink("/lists", "My Lists");
            if (user.role === "Admin") addLink("/admin/media", "Admin", "btn-pill-accent");
            nav.replaceChildren(...links, chip, logout, error);
        } catch (_) {
            // Keep the sign-in and account links when the session cannot be loaded.
        }
    }

    const authForm = document.querySelector("[data-auth-form]");
    if (authForm) loadNav(document.getElementById("authNav"), bindForm(authForm));

    return { loadNav };
})();
