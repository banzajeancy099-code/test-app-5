# AI Messenger

Application Android native Kotlin + Jetpack Compose : messagerie fictive hors ligne construite autour d'un seul modèle GGUF local partagé, avec une personnalité et une mémoire séparées pour chaque contact.

## Mémoire durable

- Les messages complets sont conservés dans Room/SQLite, sans purge automatique.
- Chaque personnage dispose d'une mémoire à long terme isolée par contactId.
- L'extraction automatique actuelle est volontairement prudente : elle enregistre les préférences formulées explicitement à la première personne et les auto-présentations simples. Les messages originaux restent toujours conservés.
- Lorsqu'une nouvelle déclaration explicite contredit une mémoire de même catégorie et de même sujet, l'ancienne version est marquée comme remplacée et conservée ; la nouvelle devient la mémoire active.
- Les souvenirs contiennent catégorie, texte, mots-clés, importance, confiance, source du message et lien vers la version remplacée.
- Une recherche plein texte SQLite FTS4 indexe les messages de plusieurs années. Le rappel combine mots-clés, souvenirs actifs, faits épinglés et échanges récents.
- Les migrations Room 1→2→3 conservent les messages existants et construisent l'index historique.

## Moteur IA local

- Intégration JNI/C++ de llama.cpp, épinglée au commit upstream `9c19a8afd114b8ebb6ba2f95385e04df4213af9c`.
- Le modèle GGUF importé depuis Android est chargé avec mmap, CPU uniquement et deux threads.
- Un seul modèle est chargé pour une génération ; le contexte et les poids sont libérés après la réponse pour limiter la RAM au repos.
- Profil initial : contexte 1024 tokens, lots de 32, réponse jusqu'à 160 tokens. Ces valeurs sont des paramètres de départ à mesurer sur l'appareil, pas une garantie de performance.
- Aucun modèle ni poids GGUF n'est stocké dans GitHub.
- La réponse IA reçoit la personnalité du contact, son état émotionnel, les souvenirs retrouvés et le fil récent. Les réponses de secours restent disponibles si le modèle est absent ou échoue.

## Fonctions de messagerie

- Création de contacts avec nom, personnalité et photo.
- Historique visible paginé, sans charger l'intégralité de l'historique en RAM.
- Appels explicitement simulés, sans audio, vidéo ni appel réel.

## Construction et validation

GitHub Actions compile l'APK Android avec Java 17, Gradle 8.9, Android NDK 27.2.12479018 et CMake 3.22.1. Le build doit encore être exécuté et vérifié ; l'intégration native n'est pas déclarée certifiée tant qu'un run CI réussi et un test sur le téléphone n'ont pas été observés.

## Limites connues

L'extraction automatique n'est pas encore une compréhension sémantique complète : elle ne mémorise que certains énoncés explicites. Les déclarations ambiguës ne doivent pas être promues automatiquement. Le rappel peut retrouver des messages anciens, mais le modèle ne peut traiter qu'une sélection tenant dans sa fenêtre de contexte. Le stockage physique du téléphone reste fini.

Le runtime est configuré pour arm64-v8a. La compatibilité avec l'architecture exacte du téléphone et la vitesse réelle doivent être vérifiées sur l'appareil.
