# Ortix Scrobbler: scrobbling locale, sincronizzato con Syncthing

Stato: 1.0 pubblicata, 1.1 ([Syncthing](syncthing.md)) provata su un telefono vero, 1.1.1 (solo icone nuove) pubblicata il 26/12/2026 · Branch: `ortix/local-syncthing-scrobbling` · Base: Pano Scrobbler 4.48 (`46aad8fa`)

## Problema

Pano Scrobbler registra gli ascolti, ma cronologia unita e statistiche richiedono un account online
(Last.fm, ListenBrainz…). Il suo "scrobble su file" scrive un file solo: due dispositivi che lo
condividono con Syncthing si creano a vicenda dei `.sync-conflict-*`, e da quel file non escono statistiche.

## Intento

Un fork con identità propria che registra gli ascolti **in locale, senza account e senza rete**, e li
unisce fra dispositivi tramite una cartella qualsiasi che Syncthing (o altro) tiene sincronizzata.

## Decisioni

1. **Ogni dispositivo scrive solo i propri file**, in aggiunta, un evento JSON per riga
   (`ortix-<dispositivo>-<anno-mese>.jsonl`). Nessun file ha due scrittori, quindi non nascono conflitti.
   Formato: [`FORMATO.md`](FORMATO.md).
2. **Il database locale è solo un indice**: sta fuori dalla cartella e si ricostruisce dai file.
3. **Prima il database, poi il file**: l'evento è salvato con lo stato "da esportare" e poi scritto in coda
   al file. Se l'app muore a metà o la cartella non è accessibile, l'evento parte al giro dopo. L'identificativo
   è deterministico, quindi una riscrittura non crea doppioni.
4. **Modifiche e cancellazioni sono altri eventi**, non riscritture. Una cancellazione vince sempre su una
   modifica; fra due modifiche vince la più recente secondo un orologio logico ibrido, che regge gli orologi sfasati.
5. **Stesso ascolto visto da due dispositivi** (es. telecomando Spotify Connect): stesso artista e titolo,
   dispositivi diversi, inizio entro metà della durata (fra 30 s e 5 min; 2 min se la durata è ignota) = un ascolto solo.
   Ripetizioni sullo stesso dispositivo non vengono mai unite. I file restano intatti: la regola vale solo per l'indice.
6. **Rete spenta di fabbrica**: senza un account online collegato, o l'opzione "ricerche online" accesa,
   l'app rifiuta ogni richiesta HTTP.
7. **Niente dell'autore originale**: via Firebase, Crashlytics, verifica licenza sul suo server, controllo
   aggiornamenti sul suo repo, chiavi API. Restano licenza GPL-3.0-or-later, crediti e collegamenti al suo progetto.

## Criteri di accettazione

Identità
- [x] Nome, icona, `applicationId` e schema dei collegamenti propri; si installa accanto all'originale.
- [x] Licenza e crediti intatti; README e schermata informazioni dicono che è un fork modificato.
- [x] Nessuna chiave, Firebase o servizio dell'autore nell'APK.

Registrazione e consultazione
- [x] Senza account e senza rete: un ascolto compare in cronologia e nelle statistiche.
- [x] Preferiti, modifica e cancellazione funzionano sullo storico locale.
- [x] Senza cartella l'app registra comunque; scegliendola dopo, lo storico già raccolto viene esportato.

Sincronizzazione
- [x] Due dispositivi con due cartelle copiate fra loro convergono allo stesso storico, in qualunque ordine arrivino i file.
- [x] Un dispositivo non scrive mai in un file altrui.
- [x] `.sync-conflict-*` letti senza doppioni e mai cancellati; temporanei di Syncthing ignorati.
- [x] Ultima riga a metà ignorata e recuperata quando il file è completo; righe rovinate saltate e contate.
- [x] Orologi sfasati non annullano modifiche o cancellazioni.
- [x] App chiusa fra database e file, o durante la scrittura: nessun ascolto perso né doppio.
- [x] Permesso sulla cartella revocato: si continua a registrare, l'app lo segnala, e al ripristino recupera.
- [x] Indice cancellato: si ricostruisce identico dalla cartella.

Rete
- [x] Configurazione di fabbrica: nessuna connessione, verificata sull'emulatore.

Senza servizi Google
- [x] Nessuna dipendenza, nemmeno transitiva, da Play Services, Firebase, ML Kit, Play Core o Billing
      (AndroidX open source sì): verificato sull'albero delle dipendenze release e sul contenuto dell'APK.
- [x] Le funzioni principali vanno su un'immagine AOSP senza Google APIs (elenco sotto; non provati widget,
      riepiloghi periodici, Android TV e login ai servizi online).

Consegna
- [x] Test automatici sui casi sopra; prova su emulatore con sessione multimediale di test e dati finti.
- [x] APK release firmato con chiave propria, tenuta fuori dal repo.
- [x] Il desktop Linux compila e, se il costo è ragionevole, usa la stessa cartella.

## Prove fatte (24/12/2026)

- **Test automatici**: 33 su registro, unione e interfaccia dati, tutti passati. Nel resto del progetto fallisce solo
  `MaiTest.parseYoutubeTitles`, che falliva già nell'originale.
- **APK release su emulatore AOSP 15** (nessun pacchetto Google), con lettore multimediale finto: avvio guidato, scelta
  della cartella con il selettore di sistema, ascolto registrato ad app chiusa, cronologia e classifiche unite con altri
  tre dispositivi (2.344 ascolti), preferito, cancellazione, ricostruzione dell'indice, convivenza con Pano Scrobbler.
- **Permesso revocato** dal sistema: due ascolti registrati lo stesso, avviso in cronologia, scritti una volta sola
  dopo aver riscelto la cartella. **Processo ucciso** con `kill -9` durante un brano: ripartito da solo, ascolto registrato.
- **Desktop Linux, due istanze con due cartelle** copiate fra loro: stesso storico, ascolto comune contato una volta,
  file a metà, temporaneo di Syncthing e `.sync-conflict-*` gestiti, preferito, modifica e cancellazione propagati.
- **Rete**: su Android zero traffico dell'app nelle statistiche di sistema con l'emulatore collegato; sul desktop
  nessuna `connect` verso indirizzi IP (`strace` dall'avvio).
- **Google**: nell'APK restano solo `accompanist-drawablepainter` e l'interfaccia `ListenableFuture`, entrambi Apache 2.0.

Non provato: telefono reale, Syncthing vero, desktop Windows, pacchetto desktop nativo, invio ai servizi online.

## Fuori portata

Importare lo storico di Last.fm, gestire Syncthing dall'app, compattare i file.
