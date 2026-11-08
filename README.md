# DocScan

Application Android (Kotlin / Jetpack Compose) de numérisation de documents, entièrement hors ligne.

## Fonctions

- Scan par caméra (CameraX) ou import depuis la galerie.
- Détection automatique des coins du document (modèle DocQuadNet-256 via ONNX Runtime), recadrage manuel par 4 poignées, redressement de perspective, filtres Original / Gris / Noir et blanc. Si aucun document n'est détecté, un message l'indique et les coins sont à ajuster à la main.
- Documents multi-pages : renommer, réordonner (appui long + glisser), supprimer, corbeille.
- Export PDF (écrivain PDF maison, JPEG embarqués sans recompression), avec OCR Tesseract optionnel (texte invisible cherchable, français + anglais) et filigrane optionnel (texte, taille, opacité, position centre / diagonale / mosaïque). Le filigrane n'est appliqué qu'au PDF : les JPEG sources ne sont pas modifiés.
- Signatures : dessin au doigt, enregistrement en PNG transparent (`filesDir/signatures`), liste et suppression. Le bouton « Signer » d'une page permet de placer / redimensionner la signature (glisser, pincer) puis de l'incruster dans le JPEG de la page. Le premier original est conservé en `page_xxx.orig.jpg` et récupérable via « Restaurer l'original ».
- Au démarrage, les fichiers temporaires orphelins de `cacheDir` (`import*`, `pending*`, `*.tmp`) sont supprimés.

## Build

Prérequis : JDK 17+ et SDK Android (compileSdk 36, minSdk 29).

```
./gradlew assembleDebug testDebugUnitTest --no-daemon --console=plain
```

L'APK de debug se trouve dans `app/build/outputs/apk/debug/`.

## Licences

- Code : Apache-2.0 (voir `LICENSE`).
- Poids du modèle DocQuadNet-256 (issu de MakeACopy, Apache-2.0) : voir `NOTICE`, y compris l'incertitude sur la licence des jeux de données d'entraînement, à faire confirmer avant publication.
- Tesseract4Android (Apache-2.0) n'est pas sur Maven Central : il est récupéré via JitPack (`https://jitpack.io`, limité au groupe `cz.adaptech.tesseract4android` dans `settings.gradle.kts`). Les données `tessdata_fast` sont sous Apache-2.0.
- ONNX Runtime : MIT (Microsoft).

## Pas encore testé sur appareil

Seuls le build et les tests unitaires JVM ont été exécutés (logique du dépôt de documents, placement du filigrane, écrivain PDF, détection mathématique). Jamais lancé sur un téléphone :

- dessin de la signature (fluidité, rendu PNG), placement par gestes et incrustation dans la page ;
- filigrane réellement dessiné à l'export, rendu du PDF dans un lecteur ;
- message « Aucun document détecté » et nettoyage du cache au démarrage ;
- caméra, détection de coins sur de vraies photos, OCR, performances sur gros documents.
