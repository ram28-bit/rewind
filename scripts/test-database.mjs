import pg from "pg";
const client = new pg.Client({
  host: "127.0.0.1",
  port: 55432,
  user: "rewind",
  password: "rewind-local-only",
  database: "postgres",
});
await client.connect();
try {
  for (const name of ["rewind_test", "rewind_surge", "rewind_render_test"]) {
    const result = await client.query(
      "SELECT 1 FROM pg_database WHERE datname=$1",
      [name],
    );
    if (!result.rowCount) await client.query(`CREATE DATABASE ${name}`);
    console.log(`${name} is ready.`);
  }
} finally {
  await client.end();
}
