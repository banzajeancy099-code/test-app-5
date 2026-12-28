# AI Messenger

Application Android native en Kotlin + Jetpack Compose : messagerie fictive hors ligne avec un seul modèle local partagé et des personnalités/mémoires séparées par contact.

## Mémoire durable et rappel

- Le transcript intégral est conservé dans Room/SQLite, sans purge ni limite d'ancienneté automatique.
- Chaque personnage possède un profil, des faits épinglés et une table de souvenirs durables isolée par son identifiant.
- Les souvenirs durables sont classés par catégorie (préférence, événement, relation, promesse, détail personnel, etc.), importance et confiance, avec mots-clés de rappel.
- Avant une réponse, l'application recherche dans les souvenirs durables et les anciens messages correspondant au message actuel, puis ajoute les échanges récents.
- Le rappel est sélectif : l'historique complet reste sur le stockage et n'est jamais chargé intégralement en RAM pour générer une réponse.
- La migration Room 1 vers 2 ajoute la mémoire durable sans supprimer les conversations déjà enregistrées.
- Aucun souvenir ni message n'est supprimé automatiquement. La suppression explicite d'une conversation reste une action distincte de l'utilisateur.

## Fonctionnalités déjà présentes

- Création de contacts avec nom, personnalité et photo.
- Import d'un fichier GGUF depuis le stockage Android vers le stockage privé de l'application, par copie en petits blocs.
- Profil de départ pour appareil à environ 2 Go de RAM : une seule instance de modèle, CPU uniquement, deux threads, contexte de départ de 768 tokens, sortie de 96 tokens et modèle non conservé chargé lorsqu'il est inactif. Ces paramètres devront être mesurés sur le téléphone.
- Appels explicitement simulés, sans communication téléphonique réelle.

## À développer

- Intégration effective du runtime natif llama.cpp/JNI : le fichier GGUF peut être importé, mais l'inférence réelle n'est pas encore branchée.
- Extraction automatique et prudente des souvenirs à partir des conversations, avec confirmation/provenance et possibilité de corriger un souvenir erroné.
- Recherche plus avancée (index plein texte SQLite/FTS et classement par pertinence) lorsque le volume d'historique augmentera.
- Initiatives spontanées, conversations entre personnages, états en ligne/hors ligne et délais de saisie.
- Tests de migration, mémoire, compilation et validation sur le téléphone.

## Limites connues

Les souvenirs et conversations peuvent être conservés sans limite logicielle de durée, mais le stockage physique du téléphone reste fini. Le modèle ne reçoit qu'une sélection de souvenirs à chaque réponse : cela protège la RAM sans effacer l'histoire. La qualité de rappel dépendra de l'indexation et du mécanisme d'extraction à intégrer.

L'application n'a pas encore été compilée ni validée sur appareil. Aucun modèle GGUF n'est inclus dans GitHub.
