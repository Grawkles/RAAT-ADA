// Comparación de lectura: node bench.js gemini [modelo]
// Lee las hojas de verdad.json con Gemini (hoja completa, una sola consulta) y cuenta aciertos y tiempo.
// Clave en C:\atools\gemini_pruebas.txt (nunca la de producción).
const fs = require("fs"), path = require("path"), { execFileSync } = require("child_process");
const verdad = JSON.parse(fs.readFileSync(path.join(__dirname, "verdad.json"), "utf8"));
const [motor = "gemini", modeloArg] = process.argv.slice(2);
const DIAS = ["domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado"];
const fechaTxt = (s) => { const [d, m] = s.split("-").map(Number); return `${s} (${DIAS[new Date(2026, m - 1, d).getDay()]})`; };
const sleep = (ms) => new Promise((ok) => setTimeout(ok, ms));

const PROMPT = (fechas) => `Foto de una hoja manuscrita de control "Manejo de Salas" de un cultivo de champiñón (puede estar girada).
Encabezado: "cultivo" = número manuscrito junto a "Cultivo #" (4 dígitos, empieza por 16; NO es "Compost #"). "celda" = junto a "Celda #" o "Incubadora #": número 1-10 + letra N o V.
Tabla: columnas Fecha | Aire | C.S | C.M | C.I | Humedad relativa | Riegos (Programado, Día, Total) | Cosecha | Observaciones (las hojas de incubación solo tienen C.S, C.M, C.I).
Cada fecha ocupa un bloque de TRES sub-renglones: arriba = mañana, medio = mediodía (guiones, ignorar), abajo = tarde. El día de la semana va escrito debajo de la fecha, en el mismo bloque.
Lee SOLO estas fechas: ${fechas}.
Copia cada número completo; si está escrito sin punto (ej. 293) ponlo con decimal (29.3). Guion o vacío = null. Aire casi siempre es guion. Temperaturas entre 10 y 40 °C: el 1 manuscrito parece 7 (79.8 es 19.8). "hr" sin %.
Responde solo JSON: {"cultivo":"","celda":"","fechas":[{"fecha":"dd-mm","manana":{"aire":null,"cs":null,"cm":null,"ci":null,"hr":null},"tarde":{"aire":null,"cs":null,"cm":null,"ci":null,"hr":null}}]}`;

async function gemini(modelo, img, prompt) {
  const key = fs.readFileSync("C:/atools/gemini_pruebas.txt", "utf8").trim();
  const body = { contents: [{ parts: [{ text: prompt }, { inline_data: { mime_type: "image/jpeg", data: fs.readFileSync(img).toString("base64") } }] }],
    generationConfig: Object.assign({ temperature: 0, responseMimeType: "application/json" }, process.env.PENSAR ? { thinkingConfig: { thinkingLevel: process.env.PENSAR } } : {}) };
  for (;;) {
    let r; try { r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${modelo}:generateContent`, { method: "POST", headers: { "x-goog-api-key": key, "Content-Type": "application/json" }, body: JSON.stringify(body), signal: AbortSignal.timeout(180000) }); } catch (e) { console.log("  [red: " + e.message + ", reintento]"); await sleep(5000); continue; }
    const j = await r.json();
    if (r.status === 429 || r.status === 503) { console.log("  [" + r.status + ", espero 20 s]"); await sleep(20000); continue; }
    if (!r.ok) throw new Error(JSON.stringify(j).slice(0, 300));
    const t = j.candidates[0].content.parts.map((p) => p.text || "").join("");
    return JSON.parse(t.slice(t.indexOf("{"), t.lastIndexOf("}") + 1));
  }
}

const num = (v) => { if (v === null || v === undefined || v === "") return null; let s = String(v).replace(",", ".").replace("%", "").trim(); if (/^\d{3}$/.test(s)) s = s.slice(0, 2) + "." + s[2]; const n = parseFloat(s); return isNaN(n) ? null : n; };

(async () => {
  let modelo = modeloArg;
  if (!modelo) {
    const key = fs.readFileSync("C:/atools/gemini_pruebas.txt", "utf8").trim();
    const l = await (await fetch("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200", { headers: { "x-goog-api-key": key } })).json();
    const v = (l.models || []).map((m) => m.name.replace("models/", "")).filter((n) => n.includes("flash") && !n.includes("lite") && !n.includes("tts") && !n.includes("image") && !n.includes("live"));
    console.log("Modelos flash disponibles:", v.join(", "));
    modelo = v.sort().reverse()[0];
  }
  console.log("Usando", motor, modelo);
  let ok = 0, total = 0, cab = 0, tiempo = 0; const errores = [];
  for (const [foto, v] of Object.entries(verdad)) {
    if (foto.startsWith("_")) continue;
    const img = path.join(__dirname, "..", "..", foto + ".jpg");   // foto original, tal cual la toma la tablet
    const t0 = Date.now();
    const r = await gemini(modelo, img, PROMPT(Object.keys(v.fechas).map(fechaTxt).join(", ")));
    const s = (Date.now() - t0) / 1000; tiempo += s;
    if (String(r.cultivo) === v.cultivo) cab++; else errores.push(`${foto} cultivo ${r.cultivo} (es ${v.cultivo})`);
    if (String(r.celda).toUpperCase() === v.celda) cab++; else errores.push(`${foto} celda ${r.celda} (es ${v.celda})`);
    for (const [f, turnos] of Object.entries(v.fechas)) {
      const leida = (r.fechas || []).find((x) => { const q = String(x.fecha).split(/[-/. ]/).map(Number); const [d, m] = f.split("-").map(Number); return q[0] === d && q[1] === m; });
      for (const [t, campos] of Object.entries(turnos)) for (const [c, esperado] of Object.entries(campos)) {
        if (esperado === null) continue;
        total++;
        const obtenido = leida && leida[t] ? num(leida[t][c]) : null;
        if (obtenido !== null && Math.abs(obtenido - esperado) < 0.01) ok++; else errores.push(`${foto} ${f} ${t} ${c}: ${obtenido} (es ${esperado})`);
      }
    }
    console.log(`  ${foto}: ${s.toFixed(1)} s`);
  }
  console.log(`\nRESULTADO ${motor} ${modelo}: números ${ok}/${total} (${(100 * ok / total).toFixed(0)} %), encabezado ${cab}/${2 * (Object.keys(verdad).length - 1)}, ${(tiempo / (Object.keys(verdad).length - 1)).toFixed(1)} s por hoja`);
  console.log("Errores:\n  " + errores.join("\n  "));
})();
