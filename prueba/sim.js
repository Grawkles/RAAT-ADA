// Simula en el PC el flujo automático de RAAT v0.8 (mismos prompts que Groq.kt).
// Uso: node sim.js 205=19-11,20-11 195=22-11,23-11
const fs = require("fs"), path = require("path"), { execFileSync } = require("child_process");
const key = fs.readFileSync("C:/atools/groq_pruebas.txt", "utf8").trim();
const kt = fs.readFileSync(path.join(__dirname, "../app/src/main/java/com/agricola/hojas/Groq.kt"), "utf8");
const sleep = (ms) => new Promise((ok) => setTimeout(ok, ms));
const DIAS = ["domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado"];
const raw = (nombre) => kt.split(`fun ${nombre}`)[1].split('"""')[1];
const REGLAS = kt.split('private const val REGLAS = """')[1].split('"""')[0];
const JSON_FECHAS = kt.split('private const val JSON_FECHAS =\n            """')[1].split('"""')[0];
const COLM = kt.split('COLUMNAS_MANEJO =\n            "')[1].split('"')[0];
const COLI = kt.split('COLUMNAS_INCUBACION = "')[1].split('"')[0];
const fechaTxt = (s) => { const [d, m] = s.split("-").map(Number); const f = new Date(2026, m - 1, d); return `${s} (${DIAS[f.getDay()]})`; };
const tmp = path.join(__dirname, "sim"); fs.mkdirSync(tmp, { recursive: true });
const ps = (args) => execFileSync("powershell", ["-NoProfile", "-ExecutionPolicy", "Bypass", "-File", ...args], { stdio: "pipe" });

async function pedir(texto, imgs) {
  const body = { model: "qwen/qwen3.8-27b", temperature: 0, response_format: { type: "json_object" },
    messages: [{ role: "user", content: [{ type: "text", text: texto }, ...imgs.map((f) => ({ type: "image_url", image_url: { url: "data:image/jpeg;base64," + fs.readFileSync(f).toString("base64") } }))] }] };
  for (;;) {
    const r = await fetch("https://api.groq.com/openai/v1/chat/completions", { method: "POST", signal: AbortSignal.timeout(150000), headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" }, body: JSON.stringify(body) });
    const j = await r.json();
    if (j.error) {
      const m = (j.error.message || "").match(/in (?:(\d+)m)?([0-9.]+)s/);
      const s = m ? (+(m[1] || 0)) * 60 + +m[2] : 20;
      console.log(`  [espera ${s.toFixed(0)} s: ${j.error.message.slice(0, 80)}]`);
      await sleep((s + 1) * 1000); continue;
    }
    gastado += j.usage.total_tokens;
    const t = j.choices[0].message.content; return JSON.parse(t.slice(t.indexOf("{"), t.lastIndexOf("}") + 1));
  }
}
let gastado = 0;
(async () => {
  for (const arg of process.argv.slice(2)) {
    const [foto, lista] = arg.split("=");
    const dias = lista.split(",");
    const fechas = dias.map(fechaTxt).join(", ");
    gastado = 0;
    let hoja = path.join(__dirname, "reducidas", foto + ".jpg");
    const pU = raw("promptUbicar(dias: List<LocalDate>) = ").replace("${listaFechas(dias)}", fechas).trim();
    let u = await pedir(pU, [hoja]);
    console.log(`\n### ${foto}: ubicar ->`, JSON.stringify(u));
    if (u.giro) {
      ps([path.join(__dirname, "tiras.ps1"), hoja, path.join(tmp, foto + "-der"), String(u.giro), "1", "1.0"]);
      hoja = path.join(tmp, foto + "-der-0.jpg");
      const u2 = await pedir(pU, [hoja]); u2.cultivo ||= u.cultivo; u2.celda ||= u.celda; u = u2;
      console.log(`   enderezada ->`, JSON.stringify(u));
    }
    const b = (u.bloques || []).filter((x) => x.y2 > x.y1);
    const z1 = b.length ? Math.max(0, Math.min(...b.map((x) => x.y1)) - 120) : 100;
    const z2 = b.length ? Math.min(1000, Math.max(...b.map((x) => x.y2)) + 120) : 1000;
    const franjas = []; let y = Math.min(Math.max(z1, 0), 850);
    for (;;) { const y2 = Math.min(y + 150, 1000); franjas.push([y, y2]); if (y2 >= z2 || y2 >= 1000) break; y += 100; }
    // tamaño de la hoja (derecha)
    const dim = execFileSync("powershell", ["-NoProfile", "-Command", `Add-Type -AssemblyName System.Drawing; $i=[System.Drawing.Image]::FromFile('${hoja}'); "$($i.Width) $($i.Height)"; $i.Dispose()`]).toString().trim().split(" ").map(Number);
    const pF = raw("promptFranja(tipoHoja: String) = ").replace(/\$\{if \(tipoHoja[^}]*\}/, (u.tipo_hoja || "").includes("incub") ? COLI : COLM)
      .replace("$REGLAS", REGLAS).replace("$JSON_FECHAS", JSON_FECHAS).trim();
    const leidas = [];
    for (const [a, c] of franjas) {
      const f = path.join(tmp, `${foto}-f${a}.jpg`);
      const ya = Math.floor(dim[1] * a / 1000), h = Math.floor(dim[1] * (c - a) / 1000);
      ps([path.join(__dirname, "recortar.ps1"), hoja, "0", String(ya), String(dim[0]), String(h), f]);
      const o = await pedir(pF, [f]);
      console.log(`   franja ${a}-${c}:`, (o.fechas || []).map((x) => x.fecha).join(" "));
      leidas.push(...(o.fechas || []));
    }
    const p = (x) => [...Object.values(x.manana || {}), ...Object.values(x.tarde || {})].filter((v) => typeof v === "string" && v).length;
    for (const d of dias) {
      const [dd, mm] = d.split("-").map(Number);
      const c = leidas.filter((x) => { const q = (x.fecha || "").split(/[-/. ]/).map(Number); return q[0] === dd && q[1] === mm; }).sort((x, y) => p(y) - p(x))[0];
      const fmt = (t) => t ? `aire ${t.aire || "-"} cs ${t.cs || "-"} cm ${t.cm || "-"} ci ${t.ci || "-"} hr ${t.hr || "-"} riego ${t.riego || "-"}` : "";
      console.log(`   RESULTADO ${d}: ` + (c ? `mañana [${fmt(c.manana)}]  tarde [${fmt(c.tarde)}]` : "NO ENCONTRADO"));
    }
    console.log(`   tokens usados: ${gastado}`);
  }
})();
