# What has been tested

Rule: a test that passed is not run again unless the code it covers changed.
`ci/only.txt` lists the UI tests of the next build; empty means all of them.

## Passed before 3.19 (do not repeat without a reason)

| Version | Run | Result |
|---|---|---|
| 3.15 | emulator | 80 of 80 |
| 3.16 | emulator | 82 of 82; Vault and file safety 40 checks; link test |
| 3.17 | emulator | 83 of 83; Carbon Red theme and folder icon seen on screen |
| 3.18 | emulator | 86 of 86; music tags 31 checks; tags screen, note title, folder color seen |
| 3.19 | emulator | 26 chosen tests, then the tag list after its fix: all passed |
| 3.19 | computer | Link test; folder sync 21 checks; cloud uploads 8 checks against a stand-in; Vault and file safety 40; music tags 31 |

## Never tried on a real device

- Fingerprint unlock of the Vault
- Automations and timed backups with the app closed
- Aura Drop share targets
- Extracting on the other device
- Resizing and rotating pictures, sorting by month and year
- Spanish texts on every screen
- Phone to phone
- Choosing an icon, cover or backup file with the system picker
- A real PC: same Wi-Fi, another network with Tailscale, "Open Aura when this computer starts"
- A real Dropbox or Google Drive account
