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

const publicWebUrl = (
  process.env.PUBLIC_WEB_URL ||
  (process.env.VERCEL_PROJECT_PRODUCTION_URL ? `https://${process.env.VERCEL_PROJECT_PRODUCTION_URL}` : "") ||
  "https://may-bidet-ba-check-before-you-sit-d-six.vercel.app"
).trim().replace(/\/+$/, "");

if (publishableKey) {
  const configContent = [
    "// Auto-generated during Vercel deploy (publishable key only — never secret key)",
    `window.MAYBIDETBA_CONFIG = ${JSON.stringify(
      {
        SUPABASE_URL: supabaseUrl,
        SUPABASE_PUBLISHABLE_KEY: publishableKey,
        PUBLIC_WEB_URL: publicWebUrl,
      },
      null,
      2
    )};`,
    "",
  ].join("\n");

  fs.writeFileSync(path.join(outDir, "config.js"), configContent, "utf8");
}

const finalCfg = fs.readFileSync(path.join(outDir, "config.js"), "utf8");
const hasPubKey = /SUPABASE_PUBLISHABLE_KEY["']?\s*:\s*["']sb_publishable_/.test(finalCfg);

console.log(
  `[Vercel Build] Built Mobile PWA into ./dist-web (SUPABASE_URL=${supabaseUrl}, publishable_key_configured=${hasPubKey})`
);
