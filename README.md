 # AI Messenger

Application Android native en Kotlin + Jetpack Compose : messagerie fictive hors ligne avec contacts personnalisables et mémoire locale persistante par contact.

## Inclus dans cette base

- Création de contacts avec nom et personnalité.
- Sélection d'une photo de contact (son affichage final reste à intégrer).
- Écran de conversation et envoi de messages.
- Historique complet conservé localement dans Room, sans suppression automatique.
- Mémoire isolée par personnage : profil, faits importants et récupération d'anciens échanges pertinents.
- Écran d'appel explicitement simulé : aucun son, aucune vidéo et aucun appel réel.

## À développer

- Intégration d'un vrai modèle local GGUF avec runtime llama.cpp/JNI. Pour l'instant, le moteur utilise des réponses provisoires à règles simples.
- Discussions spontanées entre personnages et initiatives autonomes de messages/appels simulés.
- Affichage et persistance durable des photos.
- États en ligne/hors ligne, saisie et accusés de lecture plus complets.
- Tests de compilation et validation sur téléphone Android.

## Confidentialité et sécurité

Les conversations sont stockées dans la base locale de l'application. Aucune clé API ni aucun secret ne doit être ajouté au dépôt. La compilation et les tests sur appareil ne sont pas encore certifiés.

AI Messenger