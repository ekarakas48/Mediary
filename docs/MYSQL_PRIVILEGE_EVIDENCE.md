# MySQL privilege evidence

Verified on December 1, 2026 with MySQL 8.0.46. The demonstration uses real
MySQL accounts and roles. Mediary’s application-level `Admin` and `Standard`
roles are separate and remain in `app_user.role`.

## Reproduce the run

From the Mediary project root, with MySQL 8 server and client binaries:

```bash
bash scripts/run-mysql-privilege-evidence.sh > /tmp/mediary-privileges.txt
```

The runner starts its own MySQL process with a fresh data directory, a
private Unix socket, and TCP disabled. It prints the schema and server
isolation check before creating fixtures. It maps the normal setup scripts
to `mediary_test_db` during this run. The checked-in application setup still
targets `mediary_db`. No connection is made to the development server.

MySQL generates all three account passwords at execution time. The transcript
records the SQL and results without recording generated passwords. The runner
drops its two demo accounts, roles, and probe table from the isolated instance.
Its exit handler stops only the server it started and retains the temporary
directory for verification.

## Verified results

| Account and phase | SQL operation | Observed result |
|---|---|---|
| Runtime account | `SELECT` seeded catalog | 3 titles returned |
| Runtime account | Fixture `INSERT`, role `UPDATE`, and `DELETE` | The fixture was promoted to Admin, then the remaining fixture count was 0 |
| Runtime account | `CREATE TABLE` | Denied with MySQL error 1142, SQLSTATE `42000` |
| Reader before change | `SELECT`, then `UPDATE` and `INSERT` | SELECT returned the initial row. UPDATE and INSERT were denied with error 1142 |
| Editor | `INSERT`, `UPDATE`, then `DELETE` | INSERT and UPDATE succeeded. DELETE was denied with error 1142 |
| Reader after `GRANT UPDATE` | `UPDATE` and readback | Succeeded. Readback returned `reader update after grant` |
| Reader after `REVOKE UPDATE` | `UPDATE` and readback | UPDATE was denied with error 1142. SELECT still returned `reader update after grant` |
| Editor after reader revoke | `UPDATE` and readback | Succeeded. Readback returned `editor retains update` |

The `SHOW GRANTS` output records each profile and the permission change.
The reproduction opens a new socket connection for each step, so each check
uses the role state for that phase. The application integration test separately
registers a BCrypt-backed account, promotes it with the documented SQL, signs
in again, and verifies the resulting Admin session can open Admin Studio.

[SQL statements and actual MySQL output](MYSQL_PRIVILEGE_TRANSCRIPT.txt)
[Privilege SQL](../database/privileges)
[Fresh-clone setup](SETUP.md#fresh-clone-setup)
