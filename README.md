# AI Messenger

Application Android native en Kotlin + Jetpack Compose : messagerie fictive hors ligne avec contacts IA, personnalités configurables et mémoire locale persistante par contact.

## État initial

Ce dépôt reprend la base source Engine v0.3 : interface de messagerie, stockage Room des conversations, mémoire isolée par personnage, indicateurs de présence/saisie, et écran d'appel explicitement simulé.

## Limites actuelles

- Le moteur GGUF/llama.cpp n'est pas encore intégré : les réponses restent provisoires.
- Les conversations spontanées entre personnages et les appels autonomes restent à développer.
- La compilation et les tests sur appareil doivent encore être effectués.

Aucune clé API ni aucun secret ne doit être ajouté à ce dépôt.