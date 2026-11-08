# Notes de développement

État au 2026-11-08. Voir aussi `ROADMAP.md` (scan réseau) et `docs/detection.md` (choix du modèle de détection).

## Décisions
- App Kotlin + Jetpack Compose écrite de zéro (un fork de MakeACopy a été essayé puis abandonné : base Java, ONNX Runtime à compiler soi-même).
- Détection des coins : modèle DocQuadNet-256 (poids MakeACopy, Apache-2.0 d'après leur NOTICE) via `onnxruntime-android` 1.24.1.
- PDF cherchable : écrit à la main (JPEG + texte invisible), OCR Tesseract4Android (anglais + français embarqués).
- Cible de comparaison : ClearScanner (Indy Mobile), l'app dont on veut une version open source.

## Retours de test sur téléphone
- **Détection des bords : très bonne.**
- **Netteté / filtres : après corrections, très proche de ClearScanner** (avis de l'utilisateur : « lui est très bien »).
- **Le mode noir et blanc est le moins réussi** : plus « sale » que le gris et la couleur. À privilégier : **gris ou couleur**. À refaire ou retirer.
- Ombres : un pli de la feuille et une zone de reflet laissaient une bande grise. Fenêtre d'estimation du papier réduite ; effet exact sur l'appareil à re-vérifier.

## Ce qui a amélioré la netteté
1. **Résolution** : le décodage divisait la photo par 2 (3264 px → 1632 px) ; plafond relevé à 4096 px. Page : 791×1074 → 1326×1887.
2. **Fond du papier** : estimation locale (fermeture morphologique + flou sur une copie ~300 px), division, puis courbe de tons.
3. **Courbe de tons** calée sur la sortie de ClearScanner pour la même page (point noir 60, point blanc 248, gamma 2,0, erreur moyenne ~2/255). Calée sur une seule photo.
4. Accentuation légère (0,6) pour éviter les halos.

## Comment ClearScanner semble faire (déduit des noms de fonctions et constantes, code non copié)
- Détection : contours OpenCV (gris/RGB/YCrCb), Canny, droites de Hough par côté puis intersections, score des contours ; modèle TFLite en plus. Pas de détection en direct sur l'aperçu caméra.
- Filtre document : calcul par blocs (~8000 blocs), rayon adaptatif, courbes de tons précalculées en cosinus.
- Pistes non faites : estimation du fond par blocs à rayon adaptatif (meilleure gestion des ombres franches).

## Points ouverts
- Tests sur appareil : vitesse de « Suivant », vitesse de l'OCR, glisser-déposer, signature, filigrane, export PDF.
- Mode noir et blanc : refaire ou supprimer.
- Licence des poids du modèle : couverte seulement par la NOTICE de MakeACopy, jeu de données DTD sans licence explicite. À faire confirmer avant publication.
- Tesseract4Android vient de JitPack (F-Droid : à autoriser ou à embarquer).
- Orphelins : fichiers de page caméra non enregistrés restent dans `filesDir/docs/<id>/`.
- Triangle noir possible dans un coin quand le cadre dépasse la feuille.
