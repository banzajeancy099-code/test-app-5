 # AI Messenger

Application Android native en Kotlin + Jetpack Compose : messagerie fictive hors ligne avec contacts personnalisables et mémoire locale persistante par contact.

## Inclus dans cette base

- Création de contacts avec nom et personnalité.
- Sélection, accès persistant et affichage de la photo de chaque contact.
- Écran de conversation et envoi de messages.
- Historique complet conservé localement dans Room, sans suppression automatique.
- Mémoire isolée par personnage : profil, faits importants et récupération d'anciens échanges pertinents.
- Architecture « stockage d'abord » : les écrans chargent au maximum 100 messages récents ; l'inférence ne reçoit qu'un contexte borné (12 échanges récents, jusqu'à 8 anciens échanges pertinents, 20 faits et 10 000 caractères maximum).
- Les anciens messages restent dans SQLite/Room et sont recherchés à la demande ; ils ne sont pas tous chargés en RAM pour chaque réponse.
- Profil de départ pour 2 Go de RAM : contexte natif prévu à 768 tokens, lots de 32, deux threads CPU, 96 tokens générés au maximum, mmap activé et verrouillage mémoire désactivé. Ces réglages restent à mesurer sur le téléphone.
- Écran d'appel explicitement simulé : aucun son, aucune vidéo et aucun appel réel.

## À développer

- Intégration du runtime natif llama.cpp/JNI et du cache KV borné. Pour l'instant, le fichier GGUF peut être importé et conservé en stockage privé, mais l'inférence reste provisoire.
- Discussions spontanées entre personnages et initiatives autonomes de messages/appels simulés.
- Gestion avancée des profils et des photos.
- États en ligne/hors ligne, saisie et accusés de lecture plus complets.
- Tests de compilation et validation sur téléphone Android.

## Confidentialité et sécurité

Les conversations sont stockées dans la base locale de l'application. Aucune clé API ni aucun secret ne doit être ajouté au dépôt. La compilation et les tests sur appareil ne sont pas encore certifiés.

AI Messenger