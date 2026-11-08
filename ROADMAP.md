# Feuille de route DocScan

## MAJ prévue : scanner en réseau

Se connecter à un scanner ou une imprimante multifonction du réseau local et numériser un document directement dans l'app, sans passer par la caméra.

> État : **non implémenté**. Ce document décrit le plan. Les points marqués « à vérifier » n'ont pas été confirmés.

### Protocole retenu : eSCL (AirScan / Mopria)

C'est du HTTP + XML, sans pilote, géré par la plupart des scanners et multifonctions récents (HP, Brother, Canon, Epson, Xerox, etc.). À vérifier sur le scanner de l'utilisateur avant de coder.

| Protocole | Décision | Raison |
|---|---|---|
| **eSCL** | **V1** | HTTP simple, pas de pilote, décrit par la spécification Mopria. |
| WSD (WS-Scan) | Plus tard | Surtout Windows, SOAP plus lourd. |
| SANE (`saned`, port 6566) | Plus tard | Utile pour les scanners branchés sur un PC/Raspberry Pi Linux. |
| Protocoles propriétaires | Non | Un par fabricant, non documentés. |

### Fonctionnement

1. **Découverte** : recherche mDNS/DNS-SD des services `_uscan._tcp` (HTTP) et `_uscans._tcp` (HTTPS) avec `NsdManager`. Saisie manuelle de l'adresse IP en secours.
2. **Capacités** : `GET /eSCL/ScannerCapabilities` pour lister résolutions, modes couleur, sources (vitre, chargeur automatique, recto-verso) et formats.
3. **Réglages** : l'utilisateur choisit résolution (200/300/600 dpi), couleur ou gris, source, format de papier.
4. **Numérisation** : `POST /eSCL/ScanJobs` avec un `ScanSettings` XML. La réponse donne l'adresse du travail dans l'en-tête `Location`.
5. **Récupération** : `GET <job>/NextDocument` en boucle jusqu'à ce que le scanner réponde « plus de page ». Un chargeur automatique renvoie une page par appel.
6. **Fin** : `DELETE` du travail, et gestion des erreurs (capot ouvert, bourrage papier, plus de papier) via `GET /eSCL/ScannerStatus`.
7. **Intégration** : chaque page reçue (JPEG de préférence) passe par le flux existant, **filtre → ajout au document**. L'étape de détection des bords n'est pas nécessaire pour un scan à plat, donc proposer « Recadrer » en option seulement.

### Interface

- Bouton « Scanner en réseau » dans l'écran d'un document, à côté de la caméra.
- Écran de choix du scanner (liste découverte + saisie manuelle), puis écran de réglages.
- Indicateur de progression « Page n » et bouton « Arrêter ».
- Mémoriser le dernier scanner utilisé.

### Changements techniques

- **Nouveau package** `org.docscan.app.netscan` : découverte, client eSCL, modèles XML. Partie pure (construction/lecture du XML, machine d'états du travail) séparée du réseau pour être testée en JUnit.
- **Client HTTP** : `HttpURLConnection` ou OkHttp. Préférer la bibliothèque standard pour ne pas ajouter de dépendance.
- **Tests** : faux serveur eSCL en JUnit (`com.sun.net.httpserver`) qui simule capacités, travail, plusieurs pages et erreurs.

### Points de vigilance

| Sujet | Détail |
|---|---|
| **Permissions** | L'app n'a **aucune permission réseau** aujourd'hui. Il faut ajouter `INTERNET`, `ACCESS_NETWORK_STATE`, et probablement `CHANGE_WIFI_MULTICAST_STATE` pour la découverte. Android récent exige peut-être aussi une autorisation « réseau local » (à vérifier pour la cible actuelle). |
| **Confidentialité** | La promesse « pas de réseau » change. Mettre à jour `README.md` et la NOTICE, et **limiter les requêtes aux adresses privées du réseau local** (refuser les adresses publiques) pour que l'app ne puisse pas contacter Internet. |
| **HTTP en clair** | Beaucoup de scanners parlent en HTTP simple. Android bloque le trafic en clair par défaut : autoriser via `networkSecurityConfig`, uniquement pour les adresses locales. |
| **HTTPS auto-signé** | Les scanners en HTTPS ont presque toujours un certificat auto-signé. Ne **pas** désactiver globalement la vérification des certificats : demander confirmation à l'utilisateur et épingler l'empreinte du certificat accepté. |
| **Confiance dans le réseau** | Sur un Wi-Fi public, un faux scanner peut répondre. Avertir et ne rien envoyer d'autre que la demande de scan. |
| **Mémoire** | Un scan 600 dpi en A4 est énorme. Écrire la réponse directement dans un fichier temporaire (pas en mémoire) et réduire au décodage. |
| **Compatibilité** | eSCL varie selon les modèles (formats acceptés, noms de sources, chargeur). Tester sur de vrais appareils : aucun n'a été testé. |

### Découpage du travail

| Niveau | Tâche |
|---|---|
| Facile | Bouton, écran de réglages, textes, mise à jour du README et de la NOTICE. |
| Moyen | Découverte mDNS (`NsdManager`) et saisie manuelle, intégration des pages dans le flux existant. |
| Difficile | Client eSCL complet (XML, travail multi-pages, erreurs), faux serveur de test, gestion HTTPS auto-signé avec épinglage. |

### Hors périmètre de cette MAJ

Scan en tâche de fond, envoi vers le scanner (impression), profils de scan enregistrés, WSD et SANE.

### À valider avant de commencer

1. Modèle exact du scanner de l'utilisateur et support eSCL (page web `http://<ip>/eSCL/ScannerCapabilities`).
2. Spécification eSCL (Mopria) : vérifier les noms de balises XML avant d'écrire le code.
3. Règles Android actuelles sur l'accès au réseau local pour la version cible.
