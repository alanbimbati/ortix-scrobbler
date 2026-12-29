# Manutenzione di Ortix Scrobbler

- **Compilare e provare**: `./gradlew :composeApp:jvmTest :androidApp:assembleReleaseGithub`. Fallisce da sempre il solo
  `MaiTest.parseYoutubeTitles`, già rotto nel progetto di partenza.
- **Ambiente**: JDK 25 (Gradle lo scarica da sé in `~/.gradle/jdks`), Android SDK 37; versioni delle librerie in
  `gradle/libs.versions.toml`.
- **Firma**: `local.properties` (fuori da git) indica la chiave in `~/.android-keys/scrobblerortix-release.jks`.
- **Versione**: `version.txt` (codice) e `VER_NAME` in `build.gradle.kts`.
- **Upstream**: Pano Scrobbler, base 4.48 (`46aad8fa`). Il codice Ortix sta in `ortix/`, `themes/OrtixColors.kt` e
  `it/ortix/centro/`; nei file originali le modifiche sono minime. In `PrefsScreen.kt` le voci restano nell'ordine
  originale: quali stanno in vista lo dice `mainPrefKeys`, ogni voce nuova finisce da sola sotto «Avanzate».
- **Punti fragili**: `CentroOrtix.kt` è copiato da Ortix File (`client/`) e riconosce l'app dall'impronta della firma;
  il formato degli ascolti (`docs/ortix/FORMATO.md`) è condiviso con Ortix Musica: non cambiarlo senza versione nuova.
- **Android 7**: minSdk 24 regge solo con il «core library desugaring» (vedi `docs/ortix/1.2.1.md`). Prima di pubblicare, lint `NewApi` anche su `composeApp` e una prova su un telefono con Android 7.
