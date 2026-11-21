# Mediary — API Contract v2.0 (Proposed, freeze before implementation)

**Date:** 2026-11-21  
**Owners:** Ece (authentication, reviews, library); İdil (catalog, details, admin, custom lists)  
**Base URL:** `http://localhost:8080` | JSON endpoints begin `/api`  
**Revision:** v2.0, 2026-11-21. Ownership was updated: Custom Lists moved from Ece to İdil. This change is an assignment update, not evidence that endpoints are implemented.
**Status:** The only currently implemented endpoint is `GET /api/media` with optional `q`. Everything else below is a planned interface, not finished code. Agree to changes together before implementing.

## 0. Working agreements

- Same Spring Boot project, MySQL 8.0 (`mediary_db`), Spring JDBC, Bootstrap/Thymeleaf; each person works on their own local DB and Git branch.
- Do not change `01_schema.sql`, `application.properties`, or the agreed endpoint shapes without discussing the change. Database migrations are committed as new, numbered files, and both teammates apply them.
- **Do not put any real credentials in repository files** (`.env` is ignored). Keep `.env.example` with dummy placeholder values only.
- Database primary keys: `BIGINT UNSIGNED`; JSON IDs represented as numbers (within JavaScript safe integer range for the demo). Date-times represented as ISO-8601 strings in responses; timestamps are server-generated.
- JSON request fields use **snake_case** to match existing `/api/media` responses and SQL names. JSON content type: `application/json`.
- Successful list responses: JSON arrays. Create: HTTP `201`. Read/update: `200`. Delete: `204` with empty body. Validation failure: `400`; not authenticated: `401`; forbidden: `403`; not found: `404`; conflict: `409`.
- **Auth plan:** server-side HTTP session with an `HttpOnly` cookie. Clients send same-origin cookies automatically. Session creation and role enforcement still need implementation; add CSRF protection for state-changing browser requests. Never accept `user_id` or `role` from the browser as proof of identity.
- Response errors (to be implemented consistently): `{ "error": "VALIDATION_ERROR", "message": "Rating must be 1–10" }`. Never send SQL stack traces to clients.

## 1. Already implemented (keep compatible)

### `GET /api/media` — İdil (already working baseline)

Optional query parameter `q` (title substring search). Returns up to 50 media ordered by title.

Response example:
```json
[
  {"media_id":2,"title":"Breaking Bad","release_year":2008,"genre":"Drama","media_type":"TV_Show","average_rating":0.00}
]
```

## 2. Authentication and identity — Ece

| Method | Path | Request | Response / notes |
|---|---|---|---|
| POST | `/api/auth/register` | `{ "username":"ece", "email":"e@example.com", "password":"..." }` | `201` `{ "user_id":1, "username":"ece", "role":"Standard" }`. New accounts always Standard. Password must be hashed (e.g. BCrypt). |
| POST | `/api/auth/login` | `{ "username":"ece", "password":"..." }` | `200` `{ "user_id":1,"username":"ece","role":"Standard" }` + session cookie; invalid login returns `401`. |
| GET | `/api/auth/me` | None | `200` current safe user object; unauthenticated `401`. |
| POST | `/api/auth/logout` | None | `204`; invalidates session. |

**Agreement:** Do not expose `password_hash`. Unique username/email collisions return `409`. Seed demo standard and admin test accounts locally, never commit real passwords. All ownership/role checks run server-side.

## 3. Media catalog, filters and details — İdil

### Extend `GET /api/media` without breaking `q`

Optional params: `q`, `media_type` (`Movie|TV_Show|Book`), `genre`, `year_from`, `year_to`, `min_rating` (`0..10`), `sort` (`title_asc|title_desc|year_desc|rating_desc`), `limit` (1..50, default 50). Use parameterized SQL; **sort** must be chosen from a fixed allowlist, never interpolated from user input. `min_rating` is optional; for unrated items `average_rating=0`.

### `GET /api/media/{media_id}`

Return one unified detail object, for example:
```json
{
  "media_id":1, "title":"Inception", "release_year":2010,
  "genre":"Sci-Fi", "summary":"Dream exploration",
  "media_type":"Movie", "average_rating":0.00, "total_vote_count":0,
  "details": {"duration_minutes":148, "director":"Christopher Nolan"}
}
```
For `TV_Show`, `details` has `season_count`, `episode_count`; for `Book`, `page_count`, `author`, `publisher`. Missing ID => `404`.

### `GET /api/media/{media_id}/reviews` — Ece owns data endpoint, İdil consumes it

Returns an array of public reviews in newest-first order:
```json
[{"review_id":5,"username":"ece","rating":9,"review_text":"Loved it","created_at":"2026-11-21T16:00:00"}]
```
Planned-only and in-progress records without reviews should **not** be displayed publicly as reviews. İdil may use mock JSON until Ece's endpoint is ready. Avoid exposing user email or password.

## 4. Reviews and personal library — Ece

Use `review` as the present **single per-user/per-media interaction record** (unique `(user_id, media_id)`), which stores both consumption status and optional rating/comment. `user_id` is determined from session, not a request body.

| Method | Path | Request | Response / notes |
|---|---|---|---|
| POST | `/api/reviews` | `{ "media_id":1,"status":"Finished","rating":9,"review_text":"Great" }` | `201` created record; existing (user, media) => `409`. |
| PUT | `/api/reviews/{review_id}` | `{ "status":"Finished","rating":8,"review_text":"Updated" }` | `200` updated record; only owner. |
| DELETE | `/api/reviews/{review_id}` | None | `204`; only owner. |
| GET | `/api/library` | Optional `status` | `200` array of current user's interactions joined to media; includes `review_id`, `media_id`, `title`, `media_type`, `status`, `rating`, `review_text`. |

Allowed status values in **current schema**: `Finished`, `In_Progress`, `Plan_to_Watch`, `Plan_to_Read`. Media-specific validation: `Plan_to_Read` for Book; `Plan_to_Watch` for Movie/TV_Show. A rating may be null; if present must be integer 1–10. Review text may be empty. Optional decision for later: require `Finished` before rating; **not yet enforced**.

**Critical transaction rule:** Adding, changing, removing a rating must update `media.average_rating` and `media.total_vote_count` in the **same transaction**. Count only non-NULL `rating`; the easiest consistent formula is `SELECT COUNT(rating), COALESCE(AVG(rating),0) FROM review WHERE media_id=?` after the write, then update `media`. Lock the associated media row (`SELECT ... FOR UPDATE`) or equivalent to prevent concurrent lost updates. Account deletion cascading reviews also requires maintaining rating aggregates (dedicated service delete or DB triggers / recalculation).

## 5. Custom lists — İdil

| Method | Path | Request | Response / notes |
|---|---|---|---|
| GET | `/api/lists` | None | `200` current user's lists (`list_id`, `list_name`, `description`, `created_at`). |
| POST | `/api/lists` | `{ "list_name":"2026 Favorites", "description":"My picks" }` | `201` list object. |
| PUT | `/api/lists/{list_id}` | `{ "list_name":"Favorites", "description":"Updated" }` | `200`, owner only. |
| DELETE | `/api/lists/{list_id}` | None | `204`, owner only; `list_item` rows cascade. |
| GET | `/api/lists/{list_id}/items` | None | `200` array of media in list with `added_at`, owner only for MVP. |
| POST | `/api/lists/{list_id}/items` | `{ "media_id":1 }` | `201`; same media twice => `409`. |
| DELETE | `/api/lists/{list_id}/items/{media_id}` | None | `204`. |

Use session user ownership checks; `list_item` primary key `(list_id, media_id)` already prevents duplicates.

## 6. Admin catalog CRUD — İdil

All endpoints below require an authenticated user whose **server-side** role is `Admin` (`403` for Standard).

| Method | Path | Request | Response / notes |
|---|---|---|---|
| POST | `/api/admin/media` | Unified media object with `media_type` and `details` | `201` includes new `media_id`. |
| PUT | `/api/admin/media/{media_id}` | Updated common fields + type-specific `details` | `200`; for MVP disallow changing `media_type` (`400`). |
| DELETE | `/api/admin/media/{media_id}` | None | `204`; DB cascades associated subtype/reviews/list items. |

Example create body:
```json
{
  "title":"Inception", "release_year":2010, "genre":"Sci-Fi",
  "summary":"Dream exploration", "media_type":"Movie",
  "details":{"duration_minutes":148,"director":"Christopher Nolan"}
}
```
Creation must insert into `media` **and exactly one matching subtype** within the same transaction. `media_type` cannot be changed casually; reject type changes until a full transactional migration strategy is agreed. Deleting media cascades reviews and list items; verify expected behavior.

## 7. UI screen ownership and integration

| Screen | Owner | Calls |
|---|---|---|
| Home and catalog | İdil | `GET /api/media` |
| Media detail | İdil | `GET /api/media/{id}`, `GET /api/media/{id}/reviews` (Ece endpoint) |
| Admin media form | İdil | `/api/admin/media` endpoints |
| Register/login/logout | Ece | `/api/auth/*` |
| My library and review form | Ece | `/api/library`, `/api/reviews` |
| Custom lists | İdil | `/api/lists*` |

İdil owns all list API routes, templates, and JavaScript; Ece owns the shared session authentication mechanism. İdil must use the logged-in session identity for list ownership, not a client-supplied `user_id`. Before auth is merged, İdil can test list logic with a local **test-only** principal behind a dedicated development configuration that is disabled in the final build. Keep all frontend URLs under separate template/static files per module. No need to wait for the other's endpoint: develop and test against **documented example responses**. End-to-end integration must be tested on merged `main`.

## 8. Database decisions needing sign-off (not yet implemented)

1. **Total + disjoint specialization:** report promises each `media` row has exactly one corresponding, type-matching subtype. Foreign keys do not enforce it by themselves. Transactional service operations are a minimum; document database-level limitation and consider triggers/integrity audits.
2. **Status + rating policy:** currently `review.rating` nullable (intentional refinement from interim report). Decide whether ratings require `Finished`; for now allow nullable ratings for all statuses, enforce Book vs non-Book planned statuses.
3. **Aggregate consistency:** account deletions cascade rating rows. Add consistent service-level recalculation or database trigger(s), and test concurrently.
4. **Authentication and permissions:** SQL `GRANT/REVOKE` role demonstration is **separate from application Admin/Standard roles**. Required for final report.
5. **Schema changes:** if new constraints, triggers or indexes are introduced, implement an ordered migration file (e.g. `database/04_...sql`), document it, and inform both developers.

## 9. Testing and professor's rubric

**Both developers:** document at least one valid and invalid test per endpoint. İdil additionally tests list ownership, duplicate list items, list deletion cascade and all three media subtype variations; Ece tests auth/session, rating aggregates, user-owned library and reviews. For media subtype operations test each Movie/TV_Show/Book variant, invalid media type, and rollback. For reviews test initial rating, update, remove, null rating, deletion and totals; for lists test duplicate item and cross-user access. For admin test `403` for Standard.

**Database submission requirements:** Normalization explanation through BCNF; schema and FK actions; views; indexes; DB-level `GRANT/REVOKE`; **at least 250,000 synthetic transaction rows** via bulk insertion (e.g. `review`), with sufficient distinct users/media to honor UNIQUE constraint; **at least five non-trivial analytical queries** with >=3-table joins, subqueries and/or GROUP BY/HAVING/window functions as described by the guide; index-off/index-on EXPLAIN and timing comparisons on a realistic dataset; transaction `BEGIN/COMMIT/ROLLBACK`; screenshots/evidence and final report sections.

**Final report:** real-world problem, requirements, EER, relational design + normalization, implementation (environment, SQL schema, views, data load, indexes, query plans), application walkthrough, conclusion, references. Deadline **2026-12-03 23:59**. Maintain evidence while implementing, not at the end.

## 10. Cross-team contract and integration gates

- **Ece delivers:** auth endpoints, `GET /api/auth/me`, session identity/role enforcement and CSRF mechanism; review/public-review endpoints; library endpoint; rating transaction. Ece publishes a short working-session test checklist to İdil.
- **İdil delivers:** catalog/detail/admin endpoints; **all seven Custom Lists endpoints** and associated UI, list ownership tests and list SQL; admin media transaction.
- Shared interface agreement: both teams call the same session identity, CSRF handling, `401`/`403`/`409` conventions. A user ID submitted as form data is never trusted as proof of identity.
- Integration gate A: both developers can run catalog + sample seed independently before merging.
- Integration gate B: combine Ece session auth with İdil list/admin endpoints, verify `401` guest, `403` Standard on admin, and cross-user list modification denied.
- Integration gate C: combine media details and public review feed; review aggregate correctness after update/delete; full demo flow.
- **Commit scope:** Ece edits `user/`, `review/` and their UI; İdil edits `media/`, `admin/`, `customlist/` and their UI. Shared `application.properties`, `pom.xml`, `database/` and shared layouts require a coordinated PR. Avoid modifying an Ece file to make an İdil feature work.

## 11. Safe collaboration checklist

- [ ] Both teammates agree to this API contract; save under `docs/API_CONTRACT.md` on `main` before parallel implementation.
- [ ] Both have run schema and sample seed locally and tested `GET /api/media`.
- [ ] Both understand session auth is **planned**; real login/role validation must exist before admin features are considered done.
- [ ] Both work in their named feature branch and open pull requests to `main`.
- [ ] Any cross-module dependency is mocked using the JSON structures above until merged.
- [ ] Neither uploads `.env`, SQL dumps with secrets, or real passwords.
