import EmbeddedPostgres from "embedded-postgres";
import { fileURLToPath } from "node:url";
import { existsSync } from "node:fs";
const database = new EmbeddedPostgres({
  databaseDir: fileURLToPath(new URL("../.local/postgres", import.meta.url)),
  user: "rewind",
  password: "rewind-local-only",
  port: 55432,
  persistent: true,
  authMethod: "scram-sha-256",
  postgresFlags: ["-h", "127.0.0.1"],
  autoRehydrateSymlinks: true,
});
if (
  !existsSync(
    fileURLToPath(new URL("../.local/postgres/PG_VERSION", import.meta.url)),
  )
)
  await database.initialise();
await database.start();
const client = database.getPgClient("postgres", "127.0.0.1");
await client.connect();
try {
  const result = await client.query(
    "SELECT 1 FROM pg_database WHERE datname='rewind'",
  );
  if (!result.rowCount) await client.query("CREATE DATABASE rewind");
} finally {
  await client.end();
}
console.log(
  "Rewind PostgreSQL is ready on 127.0.0.1:55432. Press Ctrl+C to stop.",
);
let stopping = false;
for (const signal of ["SIGINT", "SIGTERM"])
  process.on(signal, async () => {
    if (stopping) return;
    stopping = true;
    await database.stop();
    process.exit(0);
  });
setInterval(() => {}, 60_000);
