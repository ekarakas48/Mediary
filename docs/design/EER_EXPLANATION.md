# Mediary conceptual database design

Mediary models a catalog of films, television shows, and books, together with user interactions and user-owned collections. The conceptual model follows the terminology in the [master roadmap](../MASTER_ROADMAP.md) and [API contract](../API_CONTRACT.md). The [EER diagram](mediary_eer.mmd) represents the business rules. The [relational model](RELATIONAL_MODEL.md) specifies the stored relations and their constraints.

## Entities, identifiers, and attributes

| Entity | Primary identifier | Other attributes and meaning |
|---|---|---|
| `APP_USER` | `user_id` | `username`, `email`, `password_hash`, `role`, `registration_date`. Username and email each provide an alternative identifier. The role is an application attribute. |
| `MEDIA` | `media_id` | `title`, `release_year`, `genre`, `summary`, `average_rating`, `total_vote_count`, `media_type`. The two rating attributes are stored summaries derived from review ratings. |
| `MOVIE` | Inherited `media_id` | `duration_minutes`, `director`. |
| `TV_SHOW` | Inherited `media_id` | `season_count`, `episode_count`. |
| `BOOK` | Inherited `media_id` | `page_count`, `author`, `publisher`. |
| `REVIEW` | `review_id` | `user_id`, `media_id`, `rating`, `review_text`, `status`, `created_at`. A user/media pair is an alternative identifier. Rating and written text are optional. An interaction can therefore represent a personal library entry without a public review. |
| `CUSTOM_LIST` | `list_id` | `user_id`, `list_name`, `description`, `created_at`. |
| `LIST_ITEM` | `(list_id, media_id)` | `added_at`. Each row is the membership of one title in one list. |

The three subtypes inherit the identity and common attributes of `MEDIA`. `REVIEW` resolves the many-to-many user–media interaction relationship and stores its attributes. The library is a user-scoped query over reviews joined to media. `LIST_ITEM` resolves the many-to-many list–media membership relationship. [Base schema](../../database/01_schema.sql) · [Library query](../../src/main/java/com/mediary/review/ReviewRepository.java#L106) · [List repository](../../src/main/java/com/mediary/customlist/CustomListRepository.java#L116)

## Relationships and participation

The “children per parent” column gives the minimum and maximum participation of a parent in the relationship. Each child must participate with exactly one parent in each listed relationship.

| Parent | Child | Relationship | Children per parent | Parents per child |
|---|---|---|---|---|
| `APP_USER` | `REVIEW` | Records interactions | 0..* | 1 |
| `MEDIA` | `REVIEW` | Receives interactions | 0..* | 1 |
| `APP_USER` | `CUSTOM_LIST` | Owns collections | 0..* | 1 |
| `CUSTOM_LIST` | `LIST_ITEM` | Contains memberships | 0..* | 1 |
| `MEDIA` | `LIST_ITEM` | Appears in memberships | 0..* | 1 |
| `MEDIA` | `MOVIE`, `TV_SHOW`, or `BOOK` | Specializes into a category | 0..1 in each branch, exactly 1 across all branches conceptually | 1 |

The mandatory child participation in these relationships follows from non-null foreign keys. The two alternate-key columns in `REVIEW` enforce at most one interaction for any particular user/media pair. The primary key of `LIST_ITEM` enforces at most one membership for a particular list/media pair. [Foreign keys and keys](../../database/01_schema.sql#L24)

### Identification-dependent entities

`LIST_ITEM` is an identification-dependent associative entity. Its entire identifier comes from two parents. In generalized EER terminology it is weak with respect to identification and existence. In the stricter single-owner formulation of a weak entity, it is better described as an associative entity identified by two parent keys, since it has no separate partial key. `REVIEW` and `CUSTOM_LIST` depend on their parents for existence but each has a primary identifier of its own. The shared keys of the three subtypes express inherited identity. [Review and list DDL](../../database/01_schema.sql#L50)

## Specialization and enforcement

The intended specialization is **total and disjoint**. Every media instance belongs to exactly one subtype, and the subtype must match `MEDIA.media_type`. Totality requires a subtype row. Disjointness prohibits presence in more than one subtype. Discriminator consistency requires the row to be in the branch named by the discriminator. These are three related conditions. [Roadmap rule](../MASTER_ROADMAP.md#L103) · [API contract](../API_CONTRACT.md#L133)

| Layer | What it enforces or checks |
|---|---|
| MySQL base schema | The required enum restricts the discriminator to the declared domain. Each subtype PK/FK requires an existing media parent and permits at most one row for that parent in the individual subtype table. It permits zero subtype rows, rows in several subtype tables, and a row in a subtype that disagrees with the discriminator. |
| Java write path | Admin creation inserts the media row and the matching subtype in one transaction. Admin update rejects a supplied type change and updates the type-specific row, inserting it when missing. This protects the normal write path. A conflicting subtype row previously inserted through SQL remains possible. |
| Java read path | The media repository left-joins all subtype tables and selects the detail attributes using the stored discriminator. A missing matching row can therefore appear as null details. Extra subtype rows are ignored by this read. |
| SQL evidence | The catalog analytics script includes distinct audits for missing subtype rows, overlapping subtype rows, and discriminator mismatch. These checks can detect a violation after it exists. |

[Base schema](../../database/01_schema.sql#L12) · [Admin service](../../src/main/java/com/mediary/admin/AdminMediaService.java#L27) · [Media detail query](../../src/main/java/com/mediary/media/MediaRepository.java#L155) · [Specialization audits](../../database/04_idil_view_and_analytics.sql#L112)

MySQL constrains the review status domain and rating range. Java checks that planned reading applies to books and planned viewing applies to films or television, and derives the user ID from the authenticated session for ownership checks. Review service writes maintain media aggregates under a transaction. Direct deletion of a user can cascade review rows while retaining their former contribution in the aggregate of a surviving title. This is an outstanding consistency constraint across relations. [Review validation and transactions](../../src/main/java/com/mediary/review/ReviewService.java#L28) · [List ownership](../../src/main/java/com/mediary/customlist/CustomListService.java#L109) · [Account cascade](../../database/01_schema.sql#L60)
