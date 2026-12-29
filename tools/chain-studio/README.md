# Night Signals Chain Studio

Open [index.html](index.html) in a modern desktop browser. Keep the JavaScript and CSS files beside it. No installation, server, account or network connection is needed.

## Design a chain

1. Explore *The Hollow Trail* or use **New chain**. Click the title to set your premise and trigger.
2. Click an event in the library to add it after the selection. Dragging an event onto a card also works. Use **Custom event** for a mechanic you want to invent.
3. Set the delay in seconds, chance in percent, condition and notes. A delay starts after the previous step ends. A missed roll or unavailable effect ends the path quietly.
4. Add another event to the same parent to create a branch. Write the condition on each child. Use the plus below a card to insert a step before its existing children. Drag a card to change the parent of its whole branch.
5. Use **Preview** to step through a path. You choose which conditions and rolls succeed. Time shown is the sum of delays, excluding event durations.
6. Use **Share proposal** and **Copy proposal** to paste a readable brief into chat. For an editable revision, download the JSON and attach it with your request. Import revised JSON as a new draft through **My chains**.

The browser saves changes locally when storage is available. A different browser, profile or file path may have separate storage. Download JSON to back up important drafts. Clearing browser data can erase local drafts.

Drag the background to pan, scroll to zoom, or press the fit button to recenter. Use / to search, Ctrl+Z to undo, Ctrl+Y to redo and Delete to remove the selected step. Undo history is limited to the current editing session and resets when switching drafts.

## Scope and verification

This tool produces design proposals. Its JSON is separate from the mod configuration. The editor never starts an effect, reads a world or sends a chat message. Proposed sequences, conditions and timing need implementation review, including the director, current policy, privacy, placement and player build protections.

When opening older drafts, the editor converts retired sign and head steps into custom ideas and keeps their branches, timing and notes.

The event library follows [the event directory](../../docs/events.md), excluding retired effects, the diagnostic pair, chunk unload and world generation. Custom events and quiet endings are planning steps. Each draft is a tree of up to 100 steps rooted at trigger ID 0.

Run `node --test tools/chain-studio/model.test.js` from the repository root with a recent Node.js version. To check the UI, preview both example endings, then create a new chain, branch it, export it, import it and compare the proposal text.
