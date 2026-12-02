// Concatenate the compiled SCI engine with the Max glue into javascript/c4m.js
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";

const engine = readFileSync("build/engine/engine.js", "utf8");
const glue = readFileSync("src/js/glue.js", "utf8");
mkdirSync("javascript", { recursive: true });
writeFileSync("javascript/c4m.js", `${engine}\n${glue}`);
console.log(`wrote javascript/c4m.js (${((engine.length + glue.length) / 1024).toFixed(0)} KB)`);
