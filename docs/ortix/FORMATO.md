# Formato dei file di Ortix Scrobbler, versione 1

Ogni dispositivo scrive nella cartella condivisa **solo i propri file**, e legge quelli di tutti.
Sono file di testo UTF-8 con un oggetto JSON per riga (JSONL), apribili con qualunque editor.

## Nomi

`ortix-<dispositivo>-<anno>-<mese>.jsonl`, per esempio `ortix-3fa94c01be-2026-12.jsonl`.

- `<dispositivo>`: identificativo casuale di 10 caratteri, creato al primo avvio.
- Il mese (UTC) è quello in cui l'evento è stato **scritto**, non quello dell'ascolto.
- Si leggono tutti i file `ortix-*.jsonl`, compresi i `.sync-conflict-*` e le copie `(1)`: gli eventi
  doppi hanno lo stesso `id` e contano una volta. I temporanei di Syncthing (`.syncthing.*.tmp`,
  `~syncthing~*`) non corrispondono al nome e sono ignorati.
- L'app non cancella e non riscrive mai alcun file.

## Righe

```json
{"v":1,"id":"5b0e…","op":"scrobble","dev":"3fa94c01be","hlc":1798099200123,"ts":1798099200000,"artist":"Artista","track":"Brano","album":"Disco","durationMs":215000,"app":"org.example.player"}
{"v":1,"id":"91cd…","op":"edit","dev":"3fa94c01be","hlc":1798099300456,"artist":"Artista","track":"Brano giusto","refs":["5b0e…"]}
{"v":1,"id":"77aa…","op":"delete","dev":"b21c77e0d4","hlc":1798099400789,"refs":["5b0e…"]}
{"v":1,"id":"02fe…","op":"love","dev":"3fa94c01be","hlc":1798099500000,"artist":"Artista","track":"Brano"}
{"v":1,"id":"c3d9…","op":"device","dev":"3fa94c01be","hlc":1798099100000,"name":"Telefono"}
```

| Campo | Significato |
|---|---|
| `v` | versione del formato |
| `id` | identificativo dell'evento, al massimo 64 caratteri |
| `op` | `scrobble`, `edit`, `delete`, `love`, `unlove`, `device` |
| `dev` | dispositivo che ha scritto l'evento |
| `hlc` | orologio logico ibrido in millisecondi: l'ora del dispositivo, ma sempre maggiore di ogni evento già visto |
| `ts` | inizio dell'ascolto, millisecondi dal 1970 UTC (`scrobble`) |
| `artist`, `track` | obbligatori per `scrobble`, `edit`, `love`, `unlove` |
| `album`, `albumArtist`, `durationMs`, `app` | facoltativi |
| `refs` | gli `id` degli ascolti a cui si applicano `edit` o `delete` |
| `name` | nome leggibile del dispositivo (`device`) |

L'`id` di uno `scrobble` è formato dai primi 12 byte, in esadecimale, dello SHA-256 di
`scrobble|<dev>|<ts>|<artist>|<track>`: riscrivere lo stesso ascolto non crea doppioni.

## Lettura

1. Ciò che segue l'ultimo a capo è una riga ancora in arrivo: si ignora fino al giro dopo.
2. Una riga non valida si salta e si conta. Una riga con `v` più alto o `op` sconosciuto si ignora senza
   errore, e si rilegge dopo un aggiornamento dell'app.
3. Prima di scrivere in coda a un file che non finisce con un a capo se ne aggiunge uno, così un residuo
   non rovina la riga nuova.

## Unione

Il risultato dipende solo dall'insieme degli eventi, mai dall'ordine di arrivo.

- **Confronto dei nomi**: Unicode NFC, spazi ridotti a uno, maiuscole ignorate.
- **Stesso ascolto su due dispositivi**: stesso artista e titolo, `dev` diversi, inizio entro metà della
  durata (minimo 30 s, massimo 5 min; 2 min se la durata è ignota). Conta uno, con l'ora del primo.
  Due ascolti dello stesso dispositivo non si uniscono mai.
- **`delete`** vince sempre. Fra due **`edit`**, e fra `love` e `unlove`, vince l'`hlc` maggiore; a parità,
  `dev` e poi `id` maggiori.
- `edit` e `delete` possono arrivare prima dell'ascolto a cui si riferiscono: si applicano quando arriva.

## Fare una copia, o ripartire

I file sono la copia completa: l'indice dell'app (`ortix.db`, fuori dalla cartella) si ricostruisce da lì.
Se l'installazione viene clonata su un altro dispositivo, l'app se ne accorge leggendo eventi propri che non
ricorda di aver scritto, e prende un identificativo nuovo.

Il formato è libero: altri programmi possono leggere questi file, o aggiungere un proprio
`ortix-<altro id>-….jsonl` nella stessa cartella.
