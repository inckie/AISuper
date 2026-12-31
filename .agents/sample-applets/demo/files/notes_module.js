// A module that describes its functions. The host asks the user before the marked ones run.
var notes = ["Buy milk", "Call Anna"];

registerExports("notes", [
  { name: "list", description: "Lists the notes", parameters: [], readOnly: true },
  {
    name: "share",
    description: "Sends the notes to somebody",
    parameters: [{ name: "to", type: "string", description: "Who gets them" }],
    sensitivity: "sensitive"
  },
  { name: "clear", description: "Deletes all notes for good", parameters: [], sensitivity: "destructive" }
]);

function list() { return notes; }
function share(to) { return { success: true, message: notes.length + " notes sent to " + to + " (not really)" }; }
function clear() { notes = []; return { success: true, message: "All notes are gone" }; }
