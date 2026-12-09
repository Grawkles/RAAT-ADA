const fs = require("fs"), path = require("path");
const key = fs.readFileSync("C:/atools/groq_pruebas.txt", "utf8").trim();
const sleep = (ms) => new Promise((ok) => setTimeout(ok, ms));
const [pf, lista] = process.argv.slice(2);
(async () => {
  for (const item of lista.split(",")) {
    const [f, fechas] = item.split("=");
    const prompt = fs.readFileSync(pf, "utf8").replace("{FECHAS}", fechas.replace(/;/g, ", "));
    const img = { type: "image_url", image_url: { url: "data:image/jpeg;base64," + fs.readFileSync(path.join(__dirname, "bandas", `${f}.jpg`)).toString("base64") } };
    const body = { model: "qwen/qwen3.8-27b", temperature: 0, response_format: { type: "json_object" }, messages: [{ role: "user", content: [{ type: "text", text: prompt }, img, { type: "image_url", image_url: { url: "data:image/jpeg;base64," + fs.readFileSync(path.join(__dirname, "bandas", `${f}-hoja.jpg`)).toString("base64") } }] }] };
    let j;
    for (;;) {
      const r = await fetch("https://api.groq.com/openai/v1/chat/completions", { method: "POST", headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" }, body: JSON.stringify(body) });
      j = await r.json();
      if (j.error && j.error.code === "rate_limit_exceeded") { const m = j.error.message.match(/in ([0-9.]+)s/); await sleep(((m ? +m[1] : 20) + 1) * 1000); continue; }
      break;
    }
    console.log(`${f}: ${j.choices ? j.choices[0].message.content.replace(/\s+/g, "") : JSON.stringify(j.error)}`);
  }
})();
