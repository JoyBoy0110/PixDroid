# Lessons

- Never push to main until I say "push". Finish, test, commit locally.
- Releases only via GitHub releases; never send APKs in chat.
- Lost work: 3.21.0 was built but never committed, and a moved session dropped it. Commit as soon as a part works and push it to a side branch (never main without "push").
- Accessory mockup had hats floating or off-head: I checked only the small sheet. Zoom into every body x accessory before sending a design.
- Overwrote an existing test file with a new one. Cause: wrote without looking. Rule: check the path exists before creating a file.
- Assistant modes never switched on: automatic was off by default and Samsung reading was never confirmed on the phone. Rule: ship a feature working by default and give it a fallback when it depends on an undocumented interface.
- Shipped a notification-free wake test that could never run: the assistant service XML lacked recognitionService and I didn't check it. Rule: before building on a system role, check its manifest requirements, and show in the app when a switch can't take effect.
