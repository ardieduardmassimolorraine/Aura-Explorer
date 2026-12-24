# PC link API

The phone runs a small web server while the PC link screen is open. A browser uses it today; the desktop software will use the same calls.

## Connect

- Phone and computer on the same Wi-Fi
- Address shown on the phone, for example `http://192.168.1.20:8765`
- 6-digit PIN shown on the phone
- 5 wrong PINs lock the login until the screen is reopened

## Session

- `POST /api/login?pin=123456` with header `X-Aura: 1`
- Returns the cookie `aura`; send it with every later call

## Read

| Call | Result |
|---|---|
| `GET /api/info` | app, version, API number, free and total bytes, whether changes are allowed |
| `GET /api/list?path=DCIM` | `[{name, dir, size, time}]` |
| `GET /api/search?path=&q=photo` | same, plus `path`; up to 300 results |
| `GET /api/download?path=a/b.zip` | the file |
| `GET /api/view?path=a.jpg` | an image, shown inline |
| `GET /api/zip?path=DCIM` | the folder as a ZIP |

## Change

All need the header `X-Aura: 1` and the switch "Allow the computer to change files" on the phone.

| Call | Effect |
|---|---|
| `PUT /api/upload?path=Download&name=a.txt` | upload; body is the file, `Content-Length` required |
| `POST /api/mkdir?path=&name=New` | new folder |
| `POST /api/rename?path=a.txt&name=b.txt` | rename |
| `POST /api/trash?path=a.txt` | move to the phone's Trash |

## Limits

- Plain HTTP: use it only on a Wi-Fi network you trust
- Paths are relative to internal storage and cannot leave it
