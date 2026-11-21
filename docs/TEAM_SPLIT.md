# Mediary — parallel work agreement

## Shared contract (freeze before branching)
- DB schema: `database/01_schema.sql` (one canonical source; schema changes need teammate review).
- Java package: `com.mediary`. Endpoint prefix `/api`.
- IDs: MySQL `BIGINT UNSIGNED`; Java `Long`.
- Each developer runs MySQL locally with identical schema; no shared development database.
- Avoid editing each other's packages. Do not place features in `common/` without coordination.

## Ece — branch `feature/ece-interactions`
- Packages: `user/`, `review/`, `customlist/`.
- Register/login, user library, reviews + transactional rating aggregates, custom lists, own views and analytical queries.
- Files: `database/ece_*.sql`, `docs/ece_*.md`.
- Security: password hashes; ownership checks on all user resources; do not treat a provided user_id as authentication.

## İdil — branch `feature/idil-catalog`
- Packages: `media/`, `admin/`.
- Catalog search/filter, media detail, subtype CRUD, admin authorization, catalog views and analytical queries.
- Files: `database/idil_*.sql`, `docs/idil_*.md`.
- Catalog inserts/deletes must keep MEDIA and exactly one subtype consistent within a transaction.

## Integration contract
- Ece may call GET `/api/media` (existing) and GET `/api/media/{mediaId}` (İdil to implement).
- İdil may use user identity exposed by a shared authentication mechanism; coordinate this contract early.
- Review statuses: `Finished`, `In_Progress`, `Plan_to_Watch`, `Plan_to_Read`.
- Rating is nullable for planned/in-progress records; media average and vote count include **only non-null** ratings.
- On review insert/update/delete, recompute aggregates transactionally; updating a rating is not another vote.
- `average_rating` stored redundantly as required by the interim report; document consistency approach.

## Git workflow
1. One person creates a GitHub repository and pushes `main`.
2. Both clone and branch from `main`.
3. Open pull requests for features; do not commit directly to `main` after setup.
4. Review schema/API changes together; merge one branch at a time and smoke-test `/api/health`.

## Remaining course requirements (not implemented in starter)
- 1NF–BCNF justification, additional indexes, views, database GRANT/REVOKE role demo.
- Bulk-load >=250,000 synthetic records in main transaction table(s).
- >=5 complex analytical queries (3+ table JOIN / subquery / GROUP BY/HAVING / window functions).
- EXPLAIN ANALYZE before-vs-after index comparisons and report of timings/plans.
- Secure auth/session, full application screens, transactions with rollback tests, final demo/report.
