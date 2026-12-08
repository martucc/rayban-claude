# Claude Glasses

Claude dentro i Ray-Ban Meta (Gen 2), su Android.

Parli dal microfono degli occhiali, Claude risponde nelle casse. Quando la domanda riguarda
quello che hai davanti ("cosa sto guardando?", "leggimi questo", "traducimi il menu"), Claude
scatta da solo una foto con la fotocamera degli occhiali e la guarda. Per meteo, notizie e
orari cerca sul web.

## Come funziona

```
occhiali ──BT HFP──▶ microfono ─▶ riconoscimento vocale Android (it-IT)
                                         │
                                         ▼
                              API Anthropic (Claude) ◀── foto dagli occhiali
                                         │               (Meta Wearables DAT SDK,
                                         ▼                solo quando serve)
occhiali ◀──BT HFP── sintesi vocale Android
```

- **Fotocamera**: [Meta Wearables Device Access Toolkit](https://wearables.developer.meta.com/) 1.1.0.
  Lo stream parte solo per lo scatto e si spegne subito (batteria, LED privacy).
- **Claude**: SDK Java ufficiale `com.anthropic:anthropic-java`, chiamate dirette dal
  telefono a `api.anthropic.com`. Nessun server intermedio.
- **Chiave API**: cifrata con AES-256-GCM e chiave nell'Android Keystore; backup disattivati.

## Cosa puoi chiedere

- **Vista**: "cosa ho davanti?", "traducimi il menu", "riassumi questo foglio", "che pianta e'?", "quante calorie?", "salva questo scontrino".
- **Telefono**: "chiama mamma", "scrivi a Marco su WhatsApp che arrivo", "portami a casa", "metti i Pink Floyd su Spotify", "alza il volume", "timer 10 minuti per la pasta", "ricordami alle 18 di chiamare il meccanico", "sveglia alle 7", "aggiungi in calendario cena venerdi' alle 21", "accendi la torcia", "non disturbare".
- **Memoria**: "prendi nota...", "ricordati questo" (con foto), "dove ho messo...?", "questa e' casa mia" (luogo salvato).
- **Voce Cartesia** (opzionale): chiave da play.cartesia.ai, poi Impostazioni → Cartesia → "Mostra le voci italiane".
- **Ascolto tramite Meta** (sperimentale): "Hey Claude" con il riconoscimento vocale degli occhiali (mwdat-speech), senza aprire il canale Bluetooth "chiamata"; se non risponde l'app torna da sola al microfono Bluetooth.
- **Ti conosco**: scheda Memoria con tutto quello che Claude sa di te (per categoria, modificabile), diario delle conversazioni e identita' di Claude che si evolve nel tempo. Import da un'altra AI tramite prompt da copiare. Impara da solo a fine conversazione (Haiku) e ripensa la propria identita' ogni qualche giorno.
- **Parcheggio**: "ho parcheggiato qui", "dove ho parcheggiato?". Martucc Drive 2 lo salva da solo quando spegni la Mazda.
- **Salute**: "quanti passi ho fatto?", "come ho dormito?", "battito a riposo questa settimana", "peso e allenamenti del mese". Legge (solo lettura) da Health Connect: Impostazioni → Salute → "Collega Health Connect".
- **Messaggi**: con "Hey Claude" attivo e l'accesso alle notifiche, i messaggi in arrivo vengono letti negli occhiali e puoi rispondere a voce.
- **Giornata**: "buongiorno" (meteo, agenda, promemoria, notizie), "riepilogo spese del mese".
- **Traduttore**: "traduci quello che dice, parla spagnolo". Di' "stop" per uscire.

Note e spese finiscono anche in `Documenti/Claude` sul telefono.

## Installazione

1. **Chiave API**: creala su [console.anthropic.com](https://console.anthropic.com) e imposta
   un limite di spesa mensile basso.
2. **Developer Mode** nell'app Meta AI sul telefono: Impostazioni → app → info versione, tocca
   più volte la versione finché compare la Modalità sviluppatore, poi attivala.
3. **APK**: apri l'ultima [Release](../../releases/latest) dal telefono, scarica
   `ClaudeGlasses-N.apk` e installalo (consenti "installa app sconosciute" al browser).
4. Apri **Claude Glasses**, incolla la chiave, premi **Collega occhiali** (si apre Meta AI,
   conferma), poi **Autorizza fotocamera**.
5. Premi il microfono e parla. Di' "basta" per chiudere.

Gli aggiornamenti si installano sopra la versione precedente senza perdere le impostazioni.

## Build

Ogni push su `main` compila l'APK con GitHub Actions e lo pubblica come Release.

In locale: `./gradlew assembleRelease` (Android Studio, JDK 17).

### Firma

La CI firma sempre con la stessa chiave, tenuta nella cache di GitHub Actions. Se la cache
scade (7 giorni senza build) la chiave cambia e va disinstallata l'app una volta. Per una
chiave permanente aggiungi nei Secret del repo `SIGNING_KEYSTORE_B64` (keystore in base64,
alias `raybanclaude`) e `SIGNING_STORE_PASSWORD`.

## Limiti attuali

- L'app deve essere aperta in primo piano (niente servizio in background, per ora).
- "Hey Meta" non è usabile da app terze: si parte dal bottone.
- L'SDK Meta è in developer preview: l'app non può andare sul Play Store, solo uso personale.
