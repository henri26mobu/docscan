# Détection des 4 coins d'un document : choix du modèle

Date : 2026-11-08. Source de référence : clone MakeACopy (`~/Work/makeacopy`, Apache-2.0, lu seulement).

## Recommandation

**Réutiliser DocQuadNet-256 de MakeACopy** (`app/src/main/assets/docquad/docquadnet256_trained_opset17.ort`).

- Licence des poids : **Apache-2.0** (NOTICE §12 : "Copyright (C) 2026 Christian Kierdorf, License: Apache-2.0 ... entraîné de zéro, sans poids préentraînés, travail indépendant"). Compatible avec une app Apache-2.0 et F-Droid. Il faut conserver l'attribution (NOTICE) et le SHA-256.
- SHA-256 : `f0f2f52d7d79ff02d346c8f9d0c9e903407366aeea1747cdcff160c401e3e72a` (vérifié sur le fichier local).
- Taille : 13 404 960 octets (13,4 Mo, FP32). Une version FP16 (~6,7 Mo) est décrite dans `training/README.md` §11, mais ce fichier n'est pas livré.
- Runtime : `com.microsoft.onnxruntime:onnxruntime-android:1.24.1` (Maven Central, sans Google Play Services), exactement ce que MakeACopy utilise (`app/build.gradle` l. 225).
- Mesuré sur PC : 17 à 22 ms par inférence avec 2 threads (voir plus bas). MakeACopy annonce ~54 ms sur Pixel 7a avec 2 threads, CPU seul.

### Réserves sur la licence des poids (à traiter avant publication)
- Données d'entraînement (NOTICE §10) : UVDoc (MIT), SmartDoc 2015 (CC BY 4.0), CORD (CC BY 4.0), photos propres de l'auteur, et **DTD sans licence explicite** (utilisé seulement pour remplacer les fonds en augmentation). Le risque est faible (aucune image redistribuée, poids entraînés de zéro) mais non nul. Non vérifié juridiquement.
- Le dépôt MakeACopy n'a pas de fichier de licence séparé pour les poids ; seule la NOTICE les couvre. Si on veut une certitude, demander à l'auteur de confirmer par une issue.

## Fiche technique du modèle (lue dans le code, puis vérifiée)

| Élément | Valeur |
|---|---|
| Architecture | MobileNetV3-Large + petit FPN, sortie 64x64 |
| Entrée | `input` float32 `[1,3,256,256]`, NCHW, **RGB, valeurs /255 (0..1), pas de moyenne/écart-type** |
| Mise à l'échelle | letterbox : `s=min(256/W,256/H)`, image centrée, **remplissage noir** (comme à l'entraînement ; gris testé et mesuré moins bon) |
| Sorties | `corner_heatmaps` `[1,4,64,64]` (logits, ordre TL,TR,BR,BL) et `mask_logits` `[1,1,64,64]` (logits). Lire par nom, pas par index |
| Coins -> 256 | argmax par canal, `x256=(ix+0.5)*4`, `y256=(iy+0.5)*4` |
| 256 -> image | `x=(x256-ox)/s`, `y=(y256-oy)/s` (inverse du letterbox) |
| Confiance | `sigmoid(max du heatmap)` par coin ; coin trouvé si proche de 1 |
| Ordre des coins | horaire depuis le coin haut-gauche géométrique (pixels stockés, EXIF non appliqué) |
| Format | `.ort` (ORT format, optimisation "basic"), opset 17 |
| Opérateurs | GlobalAveragePool, HardSigmoid, Conv, Resize, Mul, `com.microsoft;FusedConv` |

Post-traitement complet de MakeACopy (`DocQuadPostprocessor.java`, 1113 lignes) : affinage sous-pixel 3x3 ou 5x5, quad dérivé du masque (`quadFromMask256`), choix entre coins et masque selon des pénalités géométriques, garde-fous "suspect", rotations multiples pour les documents inclinés de plus de 20 degrés (`RotatingDocQuadDetector`). Pour un MVP, argmax + vérification de confiance + convexité suffit ; le reste est du raffinement à reprendre au besoin (Apache-2.0, avec attribution).

### Compatibilité du `.ort` avec onnxruntime-android complet
Oui. Le dossier `ort/config` et le fichier `required_operators.config` servent à une build ORT **réduite** maison, mais MakeACopy utilise en réalité l'AAR Maven complet (commentaire `shortcut: prebuilt full ORT from Maven instead of the reduced from-source` dans `app/build.gradle`). Le `.ort` se charge donc avec l'AAR Maven (toutes les opérateurs sont dans la build complète, `FusedConv` incluse). Chargé ici avec le wheel Python complet 1.24.1 : OK. Je n'ai pas exécuté sur Android réel (non vérifié sur appareil par moi, seulement via le code et les commentaires de benchmark de l'auteur).
Attention : le format `.ort` est lié à la version d'ORT ; garder 1.24.1 côté appli comme côté conversion.

### Réentraîner / réobtenir
- `training/README.md` (31 Ko) et `training/EVALUATION.md` ; dépendances dans `training/requirements.txt` (torch, onnx, onnxsim, onnxruntime 1.24.1...).
- Pipeline : UVDoc (préentraînement) -> SmartDoc + fonds DTD + queue UVDoc -> mix avec reçus CORD, rotation +/-40 degrés. Run livré : `docquad_v6_rot40_from_v2_receipts`, epoch 35.
- Scripts : `training/scripts/train_docquad_heatmap.py`, `convert_*.py`, `mix_datasets.py`, `evaluate_docquad_models.py`.
- Export : `python -m training.docquad_m3.export_onnx --checkpoint best.pt --out best.onnx` (à utiliser de préférence au script `export_docquad_heatmap_onnx.py`), puis `training/scripts/convert_onnx_to_ort.py`.
- Les datasets et checkpoints ne sont PAS redistribués : on ne peut pas reproduire exactement les poids sans télécharger UVDoc/SmartDoc/DTD/CORD et sans les photos propres de l'auteur. Le seul moyen d'avoir ces poids exacts est le `.ort` dans le dépôt.

## Test sur PC (mesuré)

Environnement : venv dans le scratchpad, `onnxruntime==1.24.1` (CPU), 16 coeurs. Prétraitement identique à l'appli (letterbox noir, RGB/255). 50 passes après chauffe, médiane.

| Threads | Latence médiane (ms) |
|---|---|
| 1 | 33,3 |
| 2 | 17,5 à 22,3 (jusqu'à 32 sur une image, bruit) |
| 4 | 13,8 à 18,6 |

Résultats (coins en pixels de l'image d'origine, pic = sigmoid du max) :
- `dewarp_test.jpg` (1800x2400, page bombée sur fond sombre) : TL(319,394) TR(1481,394) BR(1519,2006) BL(244,2006), pics 0,95 / 0,97 / 0,97 / 0,97. Vérifié visuellement : le quad suit la page, mais, comme la page est déformée, les coins du haut et du bas tombent sur les bords de la zone courbe (bord inférieur un peu coupé). Plausible.
- `dewarp_test_asymmetric.jpg` : quasi identique, pics 0,92 à 0,98.
- Les images `app/src/androidTest/assets/*.jpg` (phone_photo, noisy_background, uneven_light, clean_scan) sont des pages synthétiques d'OCR sans vrai fond ni bords de page : le modèle encadre le bloc de texte, pics 0,26 à 0,95. **Ce ne sont pas de bons tests de détection de document**, ne pas en tirer de conclusion sur la qualité (le pic faible de 0,26 sur uneven_light est le signal "pas de document net").
- Aucune vérification de précision sur un jeu annoté : seulement 2 images exploitables. Pour la qualité réelle, s'appuyer sur `training/EVALUATION.md` (non rejoué ici) et sur un jeu de photos réelles (tables, nappes, mains) à constituer.

## Alternatives (vérification web, 2026-11-08)

| Modèle | Licence code | Licence poids | Taille | Format / entrée | Sortie | Latence | Verdict |
|---|---|---|---|---|---|---|---|
| **DocQuadNet-256 (MakeACopy)** | Apache-2.0 | Apache-2.0 (NOTICE) | 13,4 Mo | ORT, 256x256 | heatmaps 4 coins + masque | 17-22 ms PC 2 thr ; ~54 ms Pixel 7a (auteur) | **Retenu** |
| FairScan (pynicolas) | GPLv3 (app) | Non vérifié (dépôt de modèle séparé, licence non trouvée) | Non vérifié | TFLite/LiteRT, segmentation | masque (le quad est dérivé ensuite) | Non vérifié | Code GPL non réutilisable ; poids : demander à l'auteur |
| DocAligner (DocsaidLab) | Apache-2.0 | **Non indiquée** sur la page du dépôt | Non vérifié | ONNX ; régression de points 128x128 (PP-LCNet) ou heatmap | 4 coins + présence | Non publiée | Prometteur mais licence des poids à clarifier ; dépôt dépend d'un écosystème Python maison |
| U2-Net / U2-Netp | Apache-2.0 | Non indiquée | u2netp 4,7 Mo ; u2net 176 Mo | PyTorch, 320x320 recommandé | masque de saillance (objet saillant, pas document) | Non vérifié | Il faut ajouter son propre extracteur de quad ; qualité fonds difficiles non vérifiée |
| Segmentation générique (DeepLab/MobileNet) | variable | variable | variable | TFLite | masque | non vérifié | Pas de modèle précis évalué |

Je n'ai pas trouvé de comparaison de qualité sur fonds difficiles pour les alternatives : **non vérifié**. Pour DocQuadNet, l'auteur fournit des évaluations (SmartDoc, reçus CORD, tilts) dans `training/EVALUATION.md`, que je n'ai pas rejouées.

## Intégration Kotlin (onnxruntime-android)

Gradle : `implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.1")`. Copier le `.ort` dans `assets/` ; au premier lancement, le copier dans `cacheDir` (clé = versionCode) pour que ORT le charge par chemin (mmap).

```kotlin
class DocCornerDetector(ctx: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        val f = File(ctx.cacheDir, "${versionCode(ctx)}_docquad.ort")
        if (!f.exists()) ctx.assets.open("docquad/docquadnet256_trained_opset17.ort")
            .use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(2)          // 2 threads : gros coeurs ; 4 est plus lent sur big.LITTLE
        }
        session = env.createSession(f.absolutePath, opts)   // CPU uniquement : NNAPI ~12x plus lent
    }

    /** Retourne 4 coins (TL,TR,BR,BL) en pixels de bmp, ou null si non fiable. */
    fun detect(bmp: Bitmap): Quad? {
        val S = 256
        val s = minOf(S.toFloat() / bmp.width, S.toFloat() / bmp.height)
        val nw = (bmp.width * s).roundToInt(); val nh = (bmp.height * s).roundToInt()
        val ox = (S - nw) / 2f; val oy = (S - nh) / 2f

        // Letterbox noir 256x256
        val canvasBmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        Canvas(canvasBmp).apply {
            drawColor(Color.BLACK)
            drawBitmap(Bitmap.createScaledBitmap(bmp, nw, nh, true), ox.toInt().toFloat(), oy.toInt().toFloat(), null)
        }
        val px = IntArray(S * S); canvasBmp.getPixels(px, 0, S, 0, 0, S, S)
        val chw = FloatArray(3 * S * S)            // NCHW, RGB, /255, pas de mean/std
        for (i in px.indices) {
            chw[i]             = ((px[i] shr 16) and 0xFF) / 255f
            chw[S * S + i]     = ((px[i] shr 8) and 0xFF) / 255f
            chw[2 * S * S + i] = (px[i] and 0xFF) / 255f
        }

        OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, S.toLong(), S.toLong())).use { t ->
            session.run(mapOf("input" to t)).use { r ->
                @Suppress("UNCHECKED_CAST")
                val hm = (r.get("corner_heatmaps").get().value as Array<Array<Array<FloatArray>>>)[0] // [4][64][64]
                val pts = Array(4) { c ->
                    var best = -Float.MAX_VALUE; var bx = 0; var by = 0
                    for (y in 0 until 64) for (x in 0 until 64) if (hm[c][y][x] > best) { best = hm[c][y][x]; bx = x; by = y }
                    val conf = 1f / (1f + exp(-best))
                    if (conf < 0.5f) return null                 // seuil à calibrer sur tes photos
                    val x256 = (bx + 0.5f) * 4f; val y256 = (by + 0.5f) * 4f
                    PointF((x256 - ox) / s, (y256 - oy) / s)       // retour au repère de l'image
                }
                return if (isConvex(pts) && area(pts) > 0.05f * bmp.width * bmp.height) Quad(pts) else null
            }
        }
    }
    override fun close() = session.close()
}
```

Points d'attention :
- Passer au détecteur le bitmap **dans l'orientation des pixels stockés** si l'entraînement l'a ainsi (EXIF non appliqué) ; si tu appliques la rotation EXIF avant, le modèle voit une image tournée, ce qui est généralement acceptable pour un document mais peut affecter l'ordre TL/TR. Rattraper avec un tri géométrique des 4 points (`canonicalizeQuadOrderV1`).
- Pour le flux caméra en direct : réduire d'abord l'image (ex. 640 px) avant la conversion en tableau ; ne pas convertir 12 Mpx en Java. Throttler à ~5 à 10 Hz.
- Libérer les Bitmaps intermédiaires (`recycle`) ; la session ORT est un singleton.
- Utiliser le sous-pixel 3x3 si la précision du quad final compte (le recadrage final se fait à plein résolution, raffiner ensuite sur les bords avec OpenCV/Hough si besoin).

## Risques
1. Licence des poids : NOTICE seule, données avec DTD sans licence claire. Demander une confirmation écrite à l'auteur.
2. Dépendance à un seul fournisseur de poids ; non reproductible sans les données privées. Plan B : réentraîner avec UVDoc+SmartDoc+CORD (tous publics).
3. Documents très inclinés (>20 degrés) : heatmaps plates ; MakeACopy compense avec plusieurs passes tournées. À ajouter si besoin.
4. Qualité sur fonds difficiles non mesurée par moi (2 images réelles seulement). Constituer un petit jeu de test.
5. Latence mobile = chiffre de l'auteur (Pixel 7a), non mesuré ici. NNAPI/GPU à éviter.
6. Taille APK : AAR ORT complet + 13,4 Mo (chiffre de l'AAR non vérifié) ; une build ORT réduite est possible (`ort/config`), au prix de la reproductibilité F-Droid.
7. Le `.ort` est lié à la version ORT (1.24.1) ; figer la version.
