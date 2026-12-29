# <img src="composeApp/src/jvmMain/composeResources/drawable/ic_launcher_with_bg.svg" alt="icona" width="32"/> Ortix Scrobbler

Registra la musica che ascolti **sul tuo dispositivo**, senza account e senza rete, e unisce la cronologia
di tutti i tuoi dispositivi con una cartella di [Syncthing](https://syncthing.net).

> **Fork modificato.** Ortix Scrobbler è una versione modificata di
> [Pano Scrobbler](https://github.com/kawaiiDango/pano-scrobbler) di kawaiiDango, derivata dalla versione
> 4.48 (commit `46aad8fa`) e modificata da dicembre 2026. Non è l'app originale, e il suo autore non ne
> risponde: per i problemi di questa versione non scrivere a lui.

> **La 1.1 è stata provata su un telefono vero.** Le versioni dopo sono state provate su un emulatore
> Android. Tieni una copia della cartella degli ascolti.

*English: version 1.1 was tested on a real phone; later versions on an Android emulator.*

*A modified fork of Pano Scrobbler that keeps your listening history on your own devices, with no
account and no network, and merges it across devices through a folder synced by Syncthing.*

[Formato dei file](docs/ortix/FORMATO.md) • [FAQ](faq.md) • [Privacy](privacy-policy.md) • [Compilare](instructions.md)

<p><img src="zapstore/shot1.png" width="200" alt="Cronologia"> <img src="zapstore/shot2.png" width="200" alt="Classifiche"> <img src="zapstore/shot3.png" width="200" alt="Attività di ascolto"> <img src="zapstore/shot4.png" width="200" alt="Cartella condivisa"></p>

## Cosa cambia rispetto all'originale

- Cronologia, classifiche, preferiti, modifiche e cancellazioni funzionano **in locale**.
- Cartella condivisa: ogni dispositivo scrive solo i propri file di testo, quindi Syncthing non crea
  conflitti. Il formato è [aperto e documentato](docs/ortix/FORMATO.md).
- **Riconosce Syncthing** dal segnale nascosto nella cartella e, se gli dai la sua chiave, dice su quali
  dispositivi sono arrivati gli ultimi ascolti ([come funziona](docs/ortix/syncthing.md)).
- **Con l'app Ortix** installata, lo stato della sua cartella si vede senza chiavi; la chiave di Syncthing
  resta possibile, sotto «Avanzate».
- Colori comuni delle app Ortix e impostazioni con le voci rare sotto «Avanzate».
- **Rete spenta** finché non colleghi un servizio online o accendi le ricerche online.
- Niente servizi Google: né Play Services, né Firebase, né Play Billing.
- Tolti la verifica della licenza, il controllo aggiornamenti e le chiavi API dell'autore originale.
  Per usare Last.fm serve una propria chiave; ListenBrainz, Libre.fm e gli altri vanno senza. Discord Rich
  Presence e Spotify sono spenti, perché richiedono chiavi dell'app.
- Nome, icona e identificativo propri (`dev.ortix.scrobbler`): si installa accanto all'originale.

## Come si usa

1. Installa l'app e dalle il permesso di leggere le notifiche: serve a vedere cosa sta suonando.
2. Scegli la cartella condivisa (*Impostazioni → Registro locale*). Puoi anche farlo dopo, o mai.
3. Condividi quella cartella con Syncthing e sceglila anche sugli altri dispositivi.

## Features:

### For all platforms (Windows, Linux, Android, Android TV):

- No ads ever
- Scrobbles to Lastfm, Libre.fm, ListenBrainz, Teal.fm, Pleroma and other compatible services
- View song, album, artist, album artist, and tag details
- View scrobbles from a specific time, such as last year or last month
- Extract or fix metadata such as "Remastered" with regex pattern edits
- Extract the first artist from a string of all performers before scrobbling
- Block artists, songs, etc., and automatically skip or mute when they play
- Check what your followed users are listening to and view their stats
- Import and export settings, edits, and blocklists
- View charts with change indicators for specific time periods
- View scrobble count graphs and tag clouds
- Get a random song, album, or artist from your listening history
- Search Lastfm for songs, artists, or albums
- Themes
- Remember and see apps you scrobbled from and play directly in them
- Supports network proxies

### For desktop and Android (except TV):

- Scrobble to a CSV or JSONL file locally
- Interactive notification - view song info, edit, love, cancel, or block songs directly from the
  notification
- Collage generator
- Add or remove personal tags from the info screen
- Edit or delete existing scrobbles. Remembers edits
- Control Ortix Scrobbler from automation apps on Android or command-line on desktop

### Android only (except TV):

- Scrobble from apps that identify music playing around you: Pixel Now Playing, Shazam, Ambient
  Music Mod and Audile.
- Charts as a customizable home-screen widget
- Get your top scrobbles digests as a notification at the end of every week, month and year

## Credits

- [Pano Scrobbler](https://github.com/kawaiiDango/pano-scrobbler) by kawaiiDango: almost all of this app is their work.
  You can [support them](https://github.com/sponsors/kawaiiDango)
- YouTube title parser from [Web Scrobbler](https://github.com/web-scrobbler/web-scrobbler)
  and [Metadata Filter](https://github.com/web-scrobbler/metadata-filter)
- Icons from [pictogrammers.com](https://pictogrammers.com)
  and [Material Symbols](https://fonts.google.com/icons)
- Genres filter from [everynoise.com](https://everynoise.com)
- Artists list from [MusicBrainz](https://musicbrainz.org)

Thanks to the
amazing [translators](composeApp/src/commonMain/composeResources/files/crowdin_members.txt) and
everyone who reported bugs and helped the original project.

## Disclaimer

This project is not affiliated with Pano Scrobbler, Syncthing, Last.fm, Libre.fm, ListenBrainz or any other
service.

## License

SPDX-License-Identifier: GPL-3.0-or-later

Copyright of the original work: kawaiiDango and contributors. Changes: Ortix, 2026. Both are licensed under
the [GNU General Public License v3 or later](LICENSE), with no warranty.
