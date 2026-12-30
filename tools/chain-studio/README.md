# Night Signals Chain Studio

Open [index.html](index.html) in a modern browser with the JavaScript and CSS files beside it. The editor works offline. It creates design proposals and never runs commands or changes Minecraft settings.

## Edit follow-ups

1. Pick an event in the library. The number beside an event counts the outcomes you have defined. The source card shows the normal trigger or the default odds per eligible tick from the [event directory](../../docs/events.md).
2. Select **Use suggested outcomes** or **Add outcome**. Click an outcome heading to rename it. Describe distinct ways the event could end. For example, distinguish discovering a mimic from leaving it undiscovered until the shriek.
3. Use **Add follow-up** or drag an event onto an outcome. Drag the slider or type a percentage directly on the follow-up card. Each choice can use the remaining **End quietly** percentage. Other choices keep their odds. Use the side panel to set delay in seconds, required conditions and notes. New choices start at 25% or the remaining percentage, whichever is smaller.
4. Open the arrow beside a choice to edit that event’s own outcomes. The same rules apply wherever that event is reached. Use **Network** to review all sources in the draft.
5. Select **Test roll** to try the current event. Choose what happened, uncheck the effects whose conditions are unavailable, then roll. Continue from the result to decide the next outcome. The preview uses the conditions you supply and displays the delay without making you wait.

The actual opener comes from the game’s normal scheduling. After an event ends, resolve one matching outcome and draw once from 1 to 100. Each percentage reserves that many tickets. Unused chances, unavailable effects and events already played during the encounter end it quietly. Recheck the selected effect after its delay. No matching outcome also ends the encounter. These are proposed rules for review. The editor does not install them in the mod.

In **Cave echoes**, an undiscovered mimic’s shriek gives phantom mining 25%, footsteps 10% and silence 65%. Uncheck mining outside a cave and footsteps still gets 10%. The other 90% ends quietly.

## Save and share

Click the draft title to edit its name and design notes. **Share proposal** copies the rules into a chat brief or downloads editable JSON. Import a JSON file through **My drafts** to create a separate copy. Use **New draft** for a fresh network.

The editor saves in this browser when storage is available. Changing browser, profile or file path can separate your drafts. Download important work before clearing browser data. On first use, earlier drafts from this file are copied into **My drafts**. The old browser data stays untouched. Check the imported outcomes before using them. Old opener details are in draft notes, old steps become rules, and branches with the same label are numbered separately. Removed effects are archived as custom ideas.

Drag the background to pan, scroll to zoom and use the fit button to recenter. Press / to search. Ctrl+Z and Ctrl+Y undo and redo edits within the active draft. Switching drafts clears the undo history.

## Verification

Run `node --test tools/chain-studio/model.test.js` from the repository root using Node.js 22 or newer. To check the browser, test the example with and without cave eligibility, add a follow-up to another event, check Network, then export and reimport the draft and compare the proposals.
