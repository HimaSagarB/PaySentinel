import { build } from "vite";
import { writeFileSync, mkdirSync } from "node:fs";
const [bundle] = await build({
  build: {
    write: false,
    lib: { entry: "src/offline.tsx", name: "PaySentinel", formats: ["iife"] },
    cssCodeSplit: false,
  },
  define: { "process.env.NODE_ENV": JSON.stringify("production") },
});
const js = bundle.output.find((i) => i.type === "chunk").code;
const css = bundle.output.find((i) => i.fileName.endsWith(".css")).source;
mkdirSync("dist", { recursive: true });
writeFileSync(
  "dist/PaySentinel.html",
  '<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>PaySentinel AI | Offline</title><style>body{margin:0}*{box-sizing:border-box}' +
    css +
    '</style><div id="root"></div><script>' +
    js.replaceAll("</script", "<\\/script") +
    "</script></html>",
);
