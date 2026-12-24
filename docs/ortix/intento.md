# Ortix Scrobbler: scrobbling locale, sincronizzato con Syncthing

Stato: in lavorazione · Branch: `ortix/local-syncthing-scrobbling` · Base: Pano Scrobbler 4.48 (`46aad8fa`)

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
- [ ] Nome, icona, `applicationId` e schema dei collegamenti propri; si installa accanto all'originale.
- [ ] Licenza e crediti intatti; README e schermata informazioni dicono che è un fork modificato.
- [ ] Nessuna chiave, Firebase o servizio dell'autore nell'APK.

Registrazione e consultazione
- [ ] Senza account e senza rete: un ascolto compare in cronologia e nelle statistiche.
- [ ] Preferiti, modifica e cancellazione funzionano sullo storico locale.
- [ ] Senza cartella l'app registra comunque; scegliendola dopo, lo storico già raccolto viene esportato.

Sincronizzazione
- [ ] Due dispositivi con due cartelle copiate fra loro convergono allo stesso storico, in qualunque ordine arrivino i file.
- [ ] Un dispositivo non scrive mai in un file altrui.
- [ ] `.sync-conflict-*` letti senza doppioni e mai cancellati; temporanei di Syncthing ignorati.
- [ ] Ultima riga a metà ignorata e recuperata quando il file è completo; righe rovinate saltate e contate.
- [ ] Orologi sfasati non annullano modifiche o cancellazioni.
- [ ] App chiusa fra database e file, o durante la scrittura: nessun ascolto perso né doppio.
- [ ] Permesso sulla cartella revocato: si continua a registrare, l'app lo segnala, e al ripristino recupera.
- [ ] Indice cancellato: si ricostruisce identico dalla cartella.

Rete
- [ ] Configurazione di fabbrica: nessuna connessione, verificata sull'emulatore.

Senza servizi Google
- [ ] Nessuna dipendenza, nemmeno transitiva, da Play Services, Firebase, ML Kit, Play Core o Billing
      (AndroidX open source sì): verificato sull'albero delle dipendenze release e sul contenuto dell'APK.
- [ ] Tutte le funzioni vanno su un'immagine AOSP senza Google APIs.

Consegna
- [ ] Test automatici sui casi sopra; prova su emulatore con sessione multimediale di test e dati finti.
- [ ] APK release firmato con chiave propria, tenuta fuori dal repo.
- [ ] Il desktop Linux compila e, se il costo è ragionevole, usa la stessa cartella.

## Fuori portata

Importare lo storico di Last.fm, gestire Syncthing dall'app, compattare i file.
