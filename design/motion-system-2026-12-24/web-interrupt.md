# Web: menus and sheets interrupted (M2)

Chromium, computed opacity read on every frame.

| Where | Interrupted by | What happened | Result |
| --- | --- | --- | --- |
| Sort menu | closed while opening at 30 % | opacity 0.40 at the turn, largest step 0.30 (opening alone 0.47), ends 0 | turns round |
| Sort menu | opened again while closing at 30 % | opacity 0.70 at the turn, largest step 0.20 (opening alone 0.47), ends 1 | turns round |
| Sort menu | closed while opening at 70 % | opacity 0.85 at the turn, largest step 0.51 (opening alone 0.47), ends 0 | turns round |
| Sort menu | opened again while closing at 70 % | opacity 0.17 at the turn, largest step 0.26 (opening alone 0.47), ends 1 | turns round |
| Account menu (card) | closed while opening at 30 % | opacity 0.40 at the turn, largest step 0.30 (opening alone 0.47), ends 0 | turns round |
| Account menu (card) | opened again while closing at 30 % | opacity 1.00 at the turn, largest step 0.35 (opening alone 0.47), ends 1 | turns round |
| Account menu (card) | closed while opening at 70 % | opacity 0.91 at the turn, largest step 0.34 (opening alone 0.47), ends 0 | turns round |
| Account menu (card) | opened again while closing at 70 % | opacity 0.17 at the turn, largest step 0.26 (opening alone 0.47), ends 1 | turns round |
| Account sheet (phone) | closed while opening at 30 % | opacity 0.45 at the turn, largest step 0.21 (opening alone 0.19), ends 0 | turns round |
| Account sheet (phone) | opened again while closing at 30 % | opacity 0.86 at the turn, largest step 0.12 (opening alone 0.19), ends 1 | turns round |
| Account sheet (phone) | closed while opening at 70 % | opacity 0.90 at the turn, largest step 0.26 (opening alone 0.19), ends 0 | turns round |
| Account sheet (phone) | opened again while closing at 70 % | opacity 0.15 at the turn, largest step 0.18 (opening alone 0.19), ends 1 | turns round |
| Card menu | closed while opening at 30 % | opacity 0.40 at the turn, largest step 0.21 (opening alone 0.40), ends 0 | turns round |
| Card menu | opened again while closing at 30 % | opacity 0.60 at the turn, largest step 0.00 (opening alone 0.40), ends 1 | turns round |
| Card menu | closed while opening at 70 % | opacity 0.85 at the turn, largest step 0.43 (opening alone 0.40), ends 0 | turns round |
| Card menu | opened again while closing at 70 % | opacity 0.15 at the turn, largest step 0.26 (opening alone 0.40), ends 1 | turns round |
| Home row menu | closed while opening at 30 % | opacity 0.40 at the turn, largest step 0.21 (opening alone 0.47), ends 0 | turns round |
| Home row menu | opened again while closing at 30 % | opacity 0.86 at the turn, largest step 0.26 (opening alone 0.47), ends 1 | turns round |
| Home row menu | closed while opening at 70 % | opacity 0.91 at the turn, largest step 0.26 (opening alone 0.47), ends 0 | turns round |
| Home row menu | opened again while closing at 70 % | opacity 0.15 at the turn, largest step 0.26 (opening alone 0.47), ends 1 | turns round |
| Sign out question | closed while opening at 30 % | opacity 0.45 at the turn, largest step 0.21 (opening alone 0.19), ends 0 | turns round |
| Sign out question | opened again while closing at 30 % | opacity 0.60 at the turn, largest step 0.60 (opening alone 0.19), ends 1 | CHECK |
| Sign out question | closed while opening at 70 % | opacity 0.90 at the turn, largest step 0.26 (opening alone 0.19), ends 0 | turns round |
| Sign out question | opened again while closing at 70 % | opacity 0.09 at the turn, largest step 0.19 (opening alone 0.19), ends 1 | turns round |

One CHECK left: "Sign out question, opened again while closing at 30 %". A new question is a new dialog
(`ui/Confirm.tsx`), so the closing one (opacity 0.60) is replaced by one that starts from 0. Not changed here.

The account sheet's earlier jump (0.91 on reopening) is fixed: only the thrown slide is cancelled.

Not covered by this table, and left as they are: toasts, the list row's More (closes at once), a page
going back to its card (it fades). Needs a real finger: the sheet's drag and throw, the hold's buzz.
