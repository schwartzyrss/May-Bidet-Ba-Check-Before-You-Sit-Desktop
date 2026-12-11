import fs from "node:fs";
import path from "node:path";

const rootDir = process.cwd();
const srcDir = path.join(rootDir, "web");
const outDir = path.join(rootDir, "dist-web");

if (!fs.existsSync(srcDir)) {
  console.error("ERROR: ./web directory not found.");
  process.exit(1);
}

const supabaseUrl = (process.env.SUPABASE_URL || "https://rhcglsyxklgsddbjecrk.supabase.co")
  .trim()
  .replace(/\/+$/, "");
const publishableKey = (process.env.SUPABASE_PUBLISHABLE_KEY || "").trim();

if (publishableKey.startsWith("sb_secret_") || publishableKey.startsWith("service_role")) {
  console.error(
    "SECRET HYGIENE ERROR: Never pass SUPABASE_SECRET_KEY to Vercel Mobile PWA! Use SUPABASE_PUBLISHABLE_KEY only."
  );
  process.exit(1);
}

fs.rmSync(outDir, { recursive: true, force: true });
fs.cpSync(srcDir, outDir, { recursive: true });

const configContent = [
  "// Auto-generated during Vercel deploy (publishable key only — never secret key)",
  `window.MAYBIDETBA_CONFIG = ${JSON.stringify(
    {
      SUPABASE_URL: supabaseUrl,
      SUPABASE_PUBLISHABLE_KEY: publishableKey,
    },
    null,
    2
  )};`,
  "",
].join("\n");

fs.writeFileSync(path.join(outDir, "config.js"), configContent, "utf8");

console.log(
  `[Vercel Build] Built Mobile PWA into ./dist-web (SUPABASE_URL=${supabaseUrl}, publishable_key_configured=${Boolean(
    publishableKey
  )})`
);
