// Prueba la lectura de las fotos de referencia con Groq, con el mismo prompt de la app.
// Uso:  node probar.js [dd-mm de hoy, por defecto 23-11] [modelo]
// La clave se lee de C:\atools\groq.txt (no se escribe en ningún otro lado).
const fs = require("fs");
const path = require("path");
const key = fs.readFileSync("C:/atools/groq_pruebas.txt", "utf8").trim();
const [hoyTxt = "23-11", modelo = "qwen/qwen3.8-27b"] = process.argv.slice(2);
const [d, m] = hoyTxt.split("-").map(Number);
const hoy = new Date(2026, m - 1, d), ayer = new Date(2026, m - 1, d - 1);
const dm = (x) => String(x.getDate()).padStart(2, "0") + "-" + String(x.getMonth() + 1).padStart(2, "0");
const kt = fs.readFileSync(path.join(__dirname, "../app/src/main/java/com/agricola/hojas/Groq.kt"), "utf8");
let prompt = kt.split('fun prompt(hoy: LocalDate, ayer: LocalDate) = """')[1].split('""".trim()')[0].trim();
prompt = prompt.replace("${dm(ayer)}", dm(ayer)).replace("${dm(hoy)}", dm(hoy));
const carpeta = path.join(__dirname, "reducidas");
(async () => {
  const salida = [];
  for (const f of fs.readdirSync(carpeta).filter((x) => x.endsWith(".jpg"))) {
    const b64 = fs.readFileSync(path.join(carpeta, f)).toString("base64");
    const body = { model: modelo, temperature: 0, response_format: { type: "json_object" },
      messages: [{ role: "user", content: [{ type: "text", text: prompt }, { type: "image_url", image_url: { url: "data:image/jpeg;base64," + b64 } }] }] };
    const t0 = Date.now();
    let r = await fetch("https://api.groq.com/openai/v1/chat/completions", { method: "POST", headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" }, body: JSON.stringify(body) });
    if (r.status === 400) { delete body.response_format; r = await fetch("https://api.groq.com/openai/v1/chat/completions", { method: "POST", headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" }, body: JSON.stringify(body) }); }
    let j = await r.json();
    while (j.error && j.error.code === 'rate_limit_exceeded') {
      const seg = parseFloat((j.error.message.match(/try again in ([d.]+)s/) || [0, 20])[1]) + 1;
      await new Promise((ok) => setTimeout(ok, seg * 1000));
      r = await fetch('https://api.groq.com/openai/v1/chat/completions', { method: 'POST', headers: { Authorization: 'Bearer ' + key, 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
      j = await r.json();
    }
    const txt = j.choices ? j.choices[0].message.content : JSON.stringify(j.error || j);
    console.log(`\n=== ${f} (${((Date.now() - t0) / 1000).toFixed(1)} s) ===\n${txt}`);
    salida.push({ foto: f, respuesta: txt });
  }
  fs.writeFileSync(path.join(__dirname, `resultado_${modelo.replace(/\W/g, "_")}.json`), JSON.stringify(salida, null, 2));
})();
