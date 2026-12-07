<div align="center">

# StudyOnTV · Tablette / Téléphone / TV

### Réviser d'abord, regarder la télé ensuite · Chaque progrès compte

**Contrôle parental Android TV / Google TV, gestion du temps d'écran enfants et apprentissage hors ligne** — fonctionne sur tablettes, smartphones et téléviseurs Android, sans aucun serveur cloud ni abonnement.

[![Stars](https://img.shields.io/github/stars/chadyi/StudyOnTV?style=for-the-badge&logo=github&label=Stars)](https://github.com/chadyi/StudyOnTV/stargazers)
[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Website](https://img.shields.io/badge/Démo-En%20ligne-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/en/)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![License](https://img.shields.io/badge/license-Usage%20familial%20personnel-orange?style=for-the-badge)](./LICENSE)

</div>

---

[简体中文](./README.md) · [繁體中文](./README.zh-TW.md) · [English](./README.en.md) · [Tiếng Việt](./README.vi.md) · [日本語](./README.ja.md) · [한국어](./README.ko.md) · [Español](./README.es.md) · **Français** · [Deutsch](./README.de.md) · [Русский](./README.ru.md) · [ไทย](./README.th.md) · [Bahasa Indonesia](./README.id.md)

---

## Téléchargement et installation

Installez l'édition correspondant à chaque appareil du foyer (toutes partagent le même format de banques de questions et de règles) :

- [**Télécharger depuis GitHub Releases (recommandé, tous les APK)**](https://github.com/chadyi/StudyOnTV/releases/latest)
  - **APK Mobile / Tablette** : pour les téléphones et tablettes Android des enfants.
  - **APK TV (allégé)** : pour Android TV, Google TV, box TV et vidéoprojecteurs.
  - **APK Parent (`StudyOnTV Parent`)** : pour le smartphone Android des parents (découverte automatique sur le Wi-Fi local, installation sans fil sur la TV via ADB et octroi des autorisations sans clé USB ni PC).
  - **Édition Confidentialité locale (`Local-Only` / RGPD)** : zéro connexion sortante vers Internet, aucune vérification de mise à jour en ligne et aucune télémétrie — toutes les données restent strictement sur le réseau local du foyer.

**Installation rapide :**
- **Téléphone / Tablette de l'enfant** : téléchargez et installez directement l'APK Mobile.
- **Android TV / Google TV** : avec un smartphone Android, installez `StudyOnTV Parent`, activez le débogage réseau sur la TV, puis déployez l'APK TV en Wi-Fi en un clic. Vous pouvez aussi installer par clé USB ou `adb install`.
- **Parents sur iPhone / PC / Mac** : aucune application à installer — scannez le QR code affiché sur la TV ou ouvrez l'adresse locale `http://<IP>:8099/admin/` dans votre navigateur.

Au premier lancement, définissez votre mot de passe parent. Toutes les autorisations système sont optionnelles : vous pouvez commencer en mode **Étude seule (sans verrouillage)** et activer le contrôle du temps d'écran plus tard. Lors des mises à jour, installez par-dessus l'ancienne version sans la désinstaller.

👉 **[Guide complet d'installation et de débogage TV → docs/install.md](./docs/install.md)**

---

## Fonctionnalités pédagogiques et quiz hors ligne

Les enfants réalisent leurs exercices pour débloquer du temps d'écran, puis un nouveau défi apparaît lorsque le temps est écoulé. Sur tablette et téléphone : écran tactile, formules mathématiques, dictée vocale et écriture manuscrite. Sur TV : navigation fluide à la télécommande.

- **Quiz hors ligne complets** : choix unique, choix multiple, vrai/faux, texte à trous, compréhension audio et questions ouvertes. Formules mathématiques LaTeX affichées hors ligne grâce à KaTeX intégré.
- **Fiches de répétition espacée (Flashcards)** : mémorisez d'abord avec des fiches de répétition espacée (façon Anki), puis passez au mini-quiz. Les questions réussies espacent leur intervalle ; les erreurs reviennent plus tôt.
- **Modes de jeu flexibles** : séries par objectifs, séries de bonnes réponses consécutives ou pratique libre. Plages horaires configurables : « uniquement disponible sur ces créneaux » ou « révision requise uniquement sur ces créneaux » (pratique pour laisser la TV libre en journée et contrôler de 17 h à 21 h).
- **Récompenses par étoiles (1 à 5 ★)** : attribuez des minutes de temps d'écran différentes selon la difficulté, dans la limite du plafond quotidien.
- **Pool de renforcement automatique** : les erreurs s'ajoutent à une file de révision persistante (conservée après redémarrage ou changement de jour) jusqu'à ce qu'elles soient maîtrisées.
- **Correction des réponses ouvertes et manuscrites** : correction manuelle par les parents, par un Agent local, ou via une API compatible OpenAI (DeepSeek, Qwen, Ollama local sur votre PC, etc.).
- **Interface TV adaptée à la télécommande** : navigation directionnelle façon Netflix, thèmes sombre et clair, clavier système ou saisie vocale, et mise en pause automatique des vidéos en arrière-plan.

---

## Panneau parent local et respect de la vie privée (RGPD / Local-Only)

L'appareil géré héberge son propre serveur HTTP local. Les parents s'y connectent sur le même Wi-Fi avec leur mot de passe administrateur (appuyez 5 fois sur le titre de l'application ou 5 fois sur Haut avec la télécommande pour rouvrir l'écran d'association).

- **100 % local sur SQLite** : profils multi-enfants, banques de questions, images, historiques d'étude, écrits manuscrits et règles horaires restent stockés localement sur la TV ou la tablette, sans compte cloud.
- **Import / Export facile** : importez vos questions depuis Word (`.docx`), PDF, texte brut ou JSON, générez des variantes d'erreurs par IA, ou sauvegardez/restaurez l'ensemble de l'appareil en un fichier JSON.
- **Domotique & Webhooks** : compatible Home Assistant sur le réseau local et rapports quotidiens d'étude.
- **12 langues intégrées** : suit automatiquement la langue du système sur TV, mobile, app parent et panneau web (français, anglais, chinois, espagnol, allemand, japonais, coréen, vietnamien, russe, thaï et indonésien), avec changement manuel dans les paramètres.

[Documentation API banques et correction](./docs/ai-api.md) · [Règles de fonctionnement](./docs/gameplay.md) · [Exemple de banque JSON](./data/banks/open-play.json) · [Format des questions](./docs/question-format.md)

---

## Captures d'écran

<div align="center">

<img src="./docs/screenshots/fr/tablet-hub.png" width="780" alt="Espace d'étude sur tablette"><br><sub>Espace d'étude · Révisions espacées, erreurs, fiches et quiz</sub><br><br>
<img src="./docs/screenshots/fr/tablet-quiz.png" width="780" alt="Quiz sur tablette"><br><sub>Quiz tablette · Formules LaTeX hors ligne, dictée vocale et saisie</sub><br><br>
<img src="./docs/screenshots/fr/tablet-handwriting.png" width="780" alt="Écriture manuscrite sur tablette"><br><sub>Écriture manuscrite intégrée · Correction par les parents ou l'IA</sub><br><br>
<table><tr>
<td align="center"><img src="./docs/screenshots/fr/phone-quiz.png" width="240" alt="Quiz sur smartphone"><br><sub>Quiz sur smartphone</sub></td>
<td align="center"><img src="./docs/screenshots/fr/parent-home.png" width="240" alt="Accueil parent et déverrouillage rapide"><br><sub>Accueil parent &amp; déverrouillage rapide</sub></td>
<td align="center"><img src="./docs/screenshots/fr/parent-review.png" width="240" alt="Correction parent et IA"><br><sub>Correction parent &amp; IA</sub></td>
</tr></table>
<br>
<table><tr>
<td align="center"><img src="./docs/screenshots/fr/parent-wrongbook.png" width="240" alt="Carnet d'erreurs"><br><sub>Carnet d'erreurs &amp; renforcement</sub></td>
<td align="center"><img src="./docs/screenshots/fr/parent-ai-generate.png" width="240" alt="Génération de questions par IA"><br><sub>Génération de questions par IA</sub></td>
<td align="center"><img src="./docs/screenshots/fr/parent-log.png" width="240" alt="Statistiques d'apprentissage"><br><sub>Statistiques d'apprentissage</sub></td>
</tr></table>
<br>
<img src="./docs/screenshots/fr/parent-desktop.png" width="780" alt="Console parent sur ordinateur"><br><sub>Console parent sur ordinateur · Règles, banques, correction et suivi</sub><br><br>
<img src="./docs/screenshots/fr/tv-quiz.png" width="780" alt="Quiz sur Android TV"><br><sub>Quiz sur Android TV · Navigation à la télécommande et lecture vocale</sub><br><br>
<img src="./docs/screenshots/fr/tv-flashcard.png" width="780" alt="Fiches de répétition espacée sur Android TV"><br><sub>Fiches de répétition espacée sur Android TV</sub>

</div>

---

## Contrôle parental du temps d'écran

Le code natif Android valide les réponses et crédite les minutes gagnées. Seule l'utilisation réelle d'autres applications au premier plan décompte le solde : le temps passé à réviser, sur l'écran d'accueil ou écran éteint n'est jamais déduit.

- **Limites complètes** : plafond quotidien d'écran, nombre maximal de séries récompensées par jour, créneaux horaires (y compris de nuit), pauses obligatoires après usage prolongé, créneaux cours en ligne et accès adulte.
- **Autorisations optionnelles et transparentes** : la superposition (« Afficher par-dessus d'autres applications ») suffit pour démarrer ; l'accessibilité ou l'accès aux données d'utilisation affinent la détection d'applications et le blocage des Paramètres système. Une protection anti-désinstallation optionnelle (Administrateur de l'appareil) est disponible sur les appareils compatibles.
- **Démarrage automatique** : reprend après redémarrage sur Android et Android TV compatibles (pensez à autoriser l'exécution en arrière-plan dans les réglages constructeur).

---

## Foire aux questions (FAQ)

**Q : Mes données familiales sont-elles envoyées dans le cloud ?**
R : Non. Toutes les banques, règles et statistiques restent en SQLite sur l'appareil. Avec la version **Local-Only (RGPD)** (`-PlocalOnly=true`), toute connexion sortante vers Internet est bloquée.

**Q : Quels appareils sont compatibles ?**
R : Android 5.0+ sur Android TV, Google TV, box TV, tablettes et smartphones (hors Samsung Tizen et LG webOS).

**Q : L'application compagnon Parent demande-t-elle des autorisations sensibles ?**
R : Non. Son manifeste ne demande que `INTERNET` et `ACCESS_NETWORK_STATE` — aucune accessibilité ni service en arrière-plan.

**Q : Comment transférer mes banques vers une nouvelle TV ?**
R : Exportez une sauvegarde JSON dans **Paramètres → Appareil** puis importez-la sur le nouvel appareil.

👉 **[Consulter la FAQ complète → StudyOnTV Website](https://chadyi.github.io/StudyOnTV/en/faq/)**

---

## Licence

Code source disponible pour un usage familial personnel et non commercial selon les termes de [LICENSE](./LICENSE). Ce projet n'est pas sous licence MIT. Les composants tiers conservent leurs licences respectives ; voir [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).
