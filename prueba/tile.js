const fs = require("fs"), path = require("path");
const key = fs.readFileSync("C:/atools/groq_pruebas.txt", "utf8").trim();
const sleep = (ms) => new Promise((ok) => setTimeout(ok, ms));
const COLS = { manejo: "Fecha | Aire | C.S | C.M | C.I | Humedad relativa | Riego Programado | Riego Día | Riego Total | Cosecha Día | Cosecha Total | Observaciones", incubacion: "Día | Fecha | C.S | C.M | C.I | Observaciones" };
(async () => {
  for (const item of process.argv.slice(2)) {
    const [f, tipo] = item.split(":");
    const prompt = fs.readFileSync("ptile.txt", "utf8").replace("{COLUMNAS}", COLS[tipo]);
    const img = { type: "image_url", image_url: { url: "data:image/jpeg;base64," + fs.readFileSync(path.join(__dirname, "tiles", f + ".jpg")).toString("base64") } };
    const body = { model: "qwen/qwen3.8-27b", temperature: 0, response_format: { type: "json_object" }, messages: [{ role: "user", content: [{ type: "text", text: prompt }, img] }] };
    let j;
    for (;;) {
      const r = await fetch("https://api.groq.com/openai/v1/chat/completions", { method: "POST", headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" }, body: JSON.stringify(body), signal: AbortSignal.timeout(90000) });
      j = await r.json();
      if (j.error && j.error.code === "rate_limit_exceeded") { const m = j.error.message.match(/in ([0-9.]+)s/); await sleep(((m ? +m[1] : 20) + 1) * 1000); continue; }
      break;
    }
    console.log(`${f} (${j.usage ? j.usage.prompt_tokens : "?"}t): ${j.choices ? j.choices[0].message.content.replace(/\s+/g, "") : JSON.stringify(j.error)}`);
  }
})();
