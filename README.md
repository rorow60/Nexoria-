# Nexoria v1.1.0 (Paper 26.3 + Geyser) - projet complet, 33 fichiers

## 1. Compiler (ordinateur : JDK 25 + Gradle 9.2+)
    gradle build --no-daemon
Le plugin est genere dans build/libs/Nexoria-1.1.0.jar -> a mettre dans plugins/.
(IntelliJ IDEA : Ouvrir le dossier > import Gradle > Tasks > build > jar.)

## 2. Packs (textures + modeles 3D)
Au premier demarrage, le plugin extrait les packs dans plugins/Nexoria/pack/.
- Java : envoye automatiquement a la connexion (resource-pack.mode: auto -> ouvre le port TCP du serveur + 1,
  ou mode external avec ton URL).
- Bedrock : copie customcreations-bedrock.mcpack dans plugins/Geyser-Spigot/packs/ et
  customcreations_items.json dans plugins/Geyser-Spigot/custom_mappings/, mets enable-custom-content: true
  dans Geyser, redemarre. (Ou mets geyser.export: true dans config.yml pour que le plugin le fasse.)
- Si un joueur Bedrock ne peut plus se connecter : supprime ces deux fichiers dans Geyser et redemarre.

## 3. Commandes
/cc (give, list, menu, config, reload), /quete, /spawn, /setspawn, /set spawn, /shop, /sell,
/ah (sell <prix>), /balance, /pay, /eco, /opconfig, /etiquette, /trade, /tutoriel.

## Credits
Dark Fantasy Set par @yair - CC BY 4.0 (DARK_FANTASY_SET_CREDITS.txt). Cite l'auteur si tu publies le pack.
