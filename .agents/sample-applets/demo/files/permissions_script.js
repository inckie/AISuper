async function initialize() { await show(); }

async function show(answer) {
  setValue("notes", "Notes: " + ((await notes_list()).join(", ") || "none"));
  setValue("answer", answer === undefined ? "" : typeof answer === "string" ? answer : JSON.stringify(answer));
}

async function shareNotes() { await show(await notes_share("Bob")); }
async function clearNotes() { await show(await notes_clear()); }
async function locate() {
  await geoRequestPermission(); // The phone has a question of its own the first time
  await show(await geoGetCurrent());
}
async function load() { await show((await httpGet("https://example.com")).slice(0, 80)); }
