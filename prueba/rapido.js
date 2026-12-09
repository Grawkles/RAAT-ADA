// Mide el tiempo de UNA hoja con Gemini (clave de pruebas) en distintas configuraciones.
const fs = require("fs");
const key = fs.readFileSync("C:/atools/gemini_pruebas.txt", "utf8").trim();
const [modelo, pensar, img] = process.argv.slice(2);
const prompt = "Lee de esta hoja manuscrita la fila del 22-11 (domingo): C.S, C.M, C.I de la mañana (renglón de arriba) y de la tarde (renglón de abajo). Responde JSON {\"manana\":{\"cs\":\"\",\"cm\":\"\",\"ci\":\"\"},\"tarde\":{\"cs\":\"\",\"cm\":\"\",\"ci\":\"\"}}";
const gc = { temperature: 0, responseMimeType: "application/json" };
if (pensar !== "def") gc.thinkingConfig = { thinkingLevel: pensar };
const body = { contents: [{ parts: [{ text: prompt }, { inline_data: { mime_type: "image/jpeg", data: fs.readFileSync(img).toString("base64") } }] }], generationConfig: gc };
const t0 = Date.now();
fetch(`https://generativelanguage.googleapis.com/v1beta/models/${modelo}:generateContent`, { method: "POST", headers: { "x-goog-api-key": key, "Content-Type": "application/json" }, body: JSON.stringify(body), signal: AbortSignal.timeout(200000) })
  .then(async (r) => { const j = await r.json(); console.log(modelo, pensar, r.status, ((Date.now() - t0) / 1000).toFixed(1) + " s", JSON.stringify(j.usageMetadata || j.error).slice(0, 200)); if (j.candidates) console.log(j.candidates[0].content.parts.map((p) => p.text).join("").replace(/\s+/g, "")); })
  .catch((e) => console.log("ERR", e.message, ((Date.now() - t0) / 1000).toFixed(1)));
