// Iteración del prompt: node iterar.js prompt.txt "192:22-11,205:20-11" [extra JSON]
const fs = require("fs"), path = require("path");
const key = fs.readFileSync("C:/atools/groq_pruebas.txt", "utf8").trim();
const [pf, lista, extra = "{}"] = process.argv.slice(2);
const base = fs.readFileSync(pf, "utf8");
const dm = (x) => String(x.getDate()).padStart(2, "0") + "-" + String(x.getMonth() + 1).padStart(2, "0");
const sleep = (ms) => new Promise((ok) => setTimeout(ok, ms));
async function llamar(body) {
  for (;;) {
    const r = await fetch("https://api.groq.com/openai/v1/chat/completions", { method: "POST", headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" }, body: JSON.stringify(body) });
    const j = await r.json();
    if (j.error && j.error.code === "rate_limit_exceeded") { const m = j.error.message.match(/in ([0-9.]+)s/); await sleep(((m ? +m[1] : 20) + 1) * 1000); continue; }
    return j;
  }
}
(async () => {
  for (const item of lista.split(",")) {
    const [f, hoyTxt] = item.split(":");
    const [d, m] = hoyTxt.split("-").map(Number);
    const hoy = new Date(2026, m - 1, d), ayer = new Date(2026, m - 1, d - 1);
    const prompt = base.split("{AYER}").join(dm(ayer)).split("{HOY}").join(dm(hoy));
    const b64 = fs.readFileSync(path.join(__dirname, process.env.DIR||"reducidas", f + ".jpg")).toString("base64");
    const imgs0 = null; const body = Object.assign({ model: "qwen/qwen3.8-27b", temperature: 0,
      messages: [{ role: "user", content: [{ type: "text", text: prompt }, { type: "image_url", image_url: { url: "data:image/jpeg;base64," + b64 } }].concat(process.env.DIR2 ? [{ type: "image_url", image_url: { url: "data:image/jpeg;base64," + fs.readFileSync(path.join(__dirname, process.env.DIR2, f + ".jpg")).toString("base64") } }] : []) }] }, JSON.parse(extra));
    if (process.env.SWAP) { const c = body.messages[0].content; [c[1], c[2]] = [c[2], c[1]]; }
    const t0 = Date.now();
    const j = await llamar(body);
    const msg = j.choices ? j.choices[0].message : { content: JSON.stringify(j.error) };
    console.log(`\n=== ${f} hoy=${hoyTxt} (${((Date.now() - t0) / 1000).toFixed(1)} s, tokens ${j.usage ? j.usage.prompt_tokens + "+" + j.usage.completion_tokens : "?"}) ===`);
    console.log(msg.content.replace(/<think>[\s\S]*?<\/think>/, "").trim());
  }
})();
