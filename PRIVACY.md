# Privacy

[Polska wersja](PRIVACY.pl.md)

Nivert has no account, no ads and no tracking. The author runs no server and receives no data from the app.

## What the app connects to
| Address | What for | What is sent |
|---|---|---|
| `api.open-meteo.com` | weather | coordinates of the chosen city or your approximate location |
| `geocoding-api.open-meteo.com` | city search | the name you type |
| `api.nbp.pl` | exchange rates on phones with the region set to Poland | only a request for the rate table |
| `open.er-api.com` | exchange rates on phones with any other region, based on the PLN table | only a request for the rate table, without your currency or amounts |
| `github.com`, `api.github.com` | updates, about every 6 hours, also in the background, and sooner after a failed attempt | only a request for the latest release and the file download |

The name of your area is worked out from your approximate location by a system service on your phone. That service may send the coordinates to its provider, for example Google.
Each of these services also sees your IP address, as with any website you open.
“Search in Google” and maps open in your browser or another app only after you tap them, and pass on the text you typed.

## Permissions
You can refuse any of them. Only the feature that needs it will stop working.

| Permission | What for |
|---|---|
| Notification access | icon badges, the notifications widget, the island, the music player |
| Contacts | finding people and the quick contacts widget with photos |
| Calendar | the event widgets |
| Approximate location | weather and the name of the area you are in |
| Physical activity | step counter |
| Usage access | screen time and recently used apps |
| Bluetooth | battery and name of connected headphones or a watch |
| Notifications | the end of a timer, task reminders and news about a new version of Nivert |
| Installing apps | Nivert updates |

The launcher also sees the list of installed apps, because otherwise it could not show and open them.
Notification content, contacts, calendar, steps, usage data and the app list are processed on your phone and are not sent anywhere.

## Where your data is kept
- Your layout and settings are in the app's storage. If Android backup is on, the system may save them to your account.
- A Nivert backup file is created where you choose. Without a password it is **not encrypted**.
- The report of the last crash stays on your phone. You can see it in the settings, and it is shared only if you do that yourself.
- Uninstalling Nivert removes the data from the app's storage.
