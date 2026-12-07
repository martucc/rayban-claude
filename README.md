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
