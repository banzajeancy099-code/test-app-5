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
- Budget de génération provisoire limité à 256 tokens pour réduire le coût mémoire du futur moteur.
- Écran d'appel explicitement simulé : aucun son, aucune vidéo et aucun appel réel.

## À développer

- Intégration d'un vrai modèle local GGUF avec runtime llama.cpp/JNI. Pour l'instant, le moteur utilise des réponses provisoires à règles simples. Le chargement mémoire-mappé du modèle et le réglage du cache KV restent à intégrer et mesurer sur appareil.
- Discussions spontanées entre personnages et initiatives autonomes de messages/appels simulés.
- Gestion avancée des profils et des photos.
- États en ligne/hors ligne, saisie et accusés de lecture plus complets.
- Tests de compilation et validation sur téléphone Android.

## Confidentialité et sécurité

Les conversations sont stockées dans la base locale de l'application. Aucune clé API ni aucun secret ne doit être ajouté au dépôt. La compilation et les tests sur appareil ne sont pas encore certifiés.

AI Messenger