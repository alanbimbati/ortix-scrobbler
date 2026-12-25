# Riconoscere Syncthing (1.1)

## Richiesta

> Tutti devono capire in base alla cartella nascosta di Syncthing se sono in sincronizzazione, altrimenti
> devono prendere la chiave di default che c'è da Syncthing o spiegare come fare.

## Intento

Chi sceglie la cartella degli ascolti sa subito se Syncthing la conosce, senza configurare niente. Chi vuole
una conferma vera collega Syncthing con la sua chiave. L'app non dice mai più di quello che sa.

## Che cosa è stato verificato (25/12/2026)

- **Segnale**: Syncthing 2.1.7 crea `.stfolder` con dentro `syncthing-folder-<6 cifre>.txt`, che riporta
  `folderID: <id>`. Syncthing-Fork 2.2.0.2, se la cartella si aggiunge dall'app, ci mette solo
  `DO_NOT_DELETE.txt`: lì l'identificativo non c'è (verifica fatta per Ortix File).
- **Che cosa prova**: solo che la cartella è stata aggiunta a Syncthing. Syncthing 2.1.7 lo cancella
  quando si toglie la cartella, ma può restare (Syncthing-Fork ci mette un file suo) e si copia con i file.
- **Chiave predefinita**: non esiste. Ogni installazione genera la propria.
- **Chiave da Syncthing-Fork**: nessun intent, provider o servizio la restituisce (letto il manifesto e il
  sorgente della 2.2.0.2). L'esportazione della configurazione la contiene, insieme alle chiavi private del
  dispositivo e con una password facoltativa.
- **`db/completion`** dà 100% anche se l'altro dispositivo ignora un file: non basta come conferma. `db/file`
  elenca in `availability` chi, fra i dispositivi collegati adesso, dichiara la versione attuale: serve a
  coprire i ~10 secondi in cui un file nuovo non è ancora contato.
- **File ignorati dall'altro dispositivo**: Syncthing 2.1.7 li dà per ricevuti anche in `availability`, pure
  se non sono mai arrivati (provato con due Syncthing; il sorgente non scarta le versioni segnate come non
  valide). Nessuna chiamata dell'API lo rivela: l'app non può scoprirlo, quindi lo scrive.

## Stati

Le stesse parole di tutte le app Ortix.

| Stato | Quando |
|---|---|
| Non collegata | Nessun segnale; oppure, con la chiave, la cartella non risulta in Syncthing anche se il segnale c'è |
| Collegata a Syncthing | C'è il segnale; oppure, con la chiave, la cartella risulta ma nessuno ha ancora confermato |
| In sincronizzazione | Con la chiave: un dispositivo collegato deve ricevere, o questo deve ricevere da un dispositivo collegato |
| Aggiornata su <dispositivo> | Con la chiave: per Syncthing il dispositivo è collegato adesso, non gli manca nulla e ha la versione attuale del file di ascolti più recente scritto da qui |
| Syncthing spento o non raggiungibile | C'è una chiave salvata e Syncthing non risponde |

Solo «Aggiornata su» usa il colore di conferma. «Sincronizzato» non si scrive mai.

## Criteri di accettazione

Riconoscimento
- [ ] Senza chiave e senza rete l'app trova `.stfolder` nella cartella scelta.
- [ ] Lo trova anche nelle cartelle superiori, dove il sistema permette di guardare. Dove non lo permette lo dice.
- [ ] L'identificativo si usa solo se il file lo riporta.
- [ ] Copie in conflitto e file in arrivo sono contati e spiegati.

Conferma
- [ ] La chiave si incolla con un tocco; gli appunti si leggono solo in quel momento e poi si svuotano.
- [ ] In alternativa si sceglie il `config.xml` o lo `.zip` esportato: conferma prima di leggerlo, si prende solo la chiave (e indirizzo).
- [ ] Solo indirizzi di questo dispositivo, solo GET, nessun proxy o rinvio. Su HTTPS vale il certificato visto al primo collegamento.
- [ ] Un ascolto appena scritto e non ancora visto da Syncthing non risulta mai «Aggiornata su».
- [ ] «Aggiornata su» è sempre accompagnata dall'avviso sui file ignorati, che Syncthing non segnala.
- [ ] Cartella in pausa, in sola ricezione, con errori o non condivisa: mai «Aggiornata su», e il motivo è scritto.

Chiave
- [ ] Su Android è cifrata con una chiave dell'Android Keystore, fuori dai backup e dall'esportazione delle impostazioni.
- [ ] Sul desktop non si salva: si rilegge dal file di configurazione di Syncthing, se l'utente ha detto di sì, o vale fino alla chiusura.
- [ ] Mai nei log, nei messaggi, nelle schermate o nella cartella condivisa.

Guida
- [ ] Senza segnale: passi brevi in italiano, apri Syncthing-Fork (o cercalo, se manca), copia il percorso, «Ricontrolla».

Non cambia
- [ ] Senza Syncthing e senza chiave l'app funziona come prima, e non apre nessuna connessione.

Prove: con segnale, senza, segnale in cartella superiore, Syncthing spento, chiave errata, sincronizzazione incompleta.
