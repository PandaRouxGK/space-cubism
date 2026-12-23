# Space Cubism — plan

Mod d'exploration spatiale pour Minecraft 26.4.1 Fabric, compatible avec Cubism 26.4.1 et Sable 26.4.1.
Esprit : Cosmic Horizons, mais avec les planètes-cubes de Cubism et les vaisseaux physiques de Sable.
Licence MIT. Code dans `mods/space-cubism` du dossier de travail 26.4Fabric.

## 1. Ce que Cubism et Sable donnent déjà

### Cubism (`mods/cubism`, fork `port/26.4`)

- **Un monde = un cube planétaire.** `SeamLayout` stocke les 6 faces comme 6 régions le long de +X
  (`spacing` par face), plus une région `SPACE` à `SPACE_X = -10_000_000` (`SPACE_HALF = 8_000_000`).
  `emptyChunk()` y fait des chunks vides : la région espace ne coûte presque rien à charger.
- **Gravité directionnelle et affaiblie.** `CubeGravity.airGravity()` pointe vers le centre sur chaque face.
  En espace, `spacePull()` tourne la direction vers le centre jusqu'à l'exosphère
  (`sqrt(3) * stratosphereTop + 20`), puis l'attire vers zéro sur `EXOSPHERE_FADE = 120` blocs.
  Le poids s'annule donc déjà au-dessus de la planète.
- **Un seul soleil.** `CubeTime` fait tourner le cube sous un soleil fixe : chaque face a son heure locale.
  `CubeSky` dessine le noir étoilé, l'air, et `PlanetView` affiche le cube vu de l'espace à partir d'une
  carte grossière `PlanetMap` (64×64 cellules par face) envoyée par le serveur.
- **Dimensions et portails.** Le preset `cube.json` met Cubism sur `minecraft:overworld` et un Nether-cube
  plus petit sur `minecraft:the_nether`. Les portails Vanilla restent le seul passage entre dimensions.
- **Taille.** `CubePlanetMath` : 7 chunks (Pocket), 24 (Tiny), 80 (Large), 512 (Colossal), 62500 (≈1 000 000 blocs).
  `SeamLayout.Shape` est la seule chose dont le client a besoin pour reconstruire le cube d'un niveau.

### Sable (`mods/sable`)

- **Sub-levels physiques.** `SubLevelAssemblyHelper.assembleBlocks()` transforme des blocs posés dans le monde
  en `ServerSubLevel` (grille de plots, `LevelPlot`) avec un corps rigide Rapier.
- **Poussée.** `BlockEntityPropeller` + `BlockEntitySubLevelPropellerActor` montrent le modèle à suivre :
  un bloc calcule sa poussée et l'applique par `QueuedForceGroup.applyAndRecordPointForce()`
  (`ForceGroups.PROPULSION`) dans `sable$physicsTick`. `RigidBodyHandle` offre aussi
  `applyImpulseAtPoint()`, `applyLinearAndTorqueImpulse()` et `teleport()`.
- **Physique par dimension.** `DimensionPhysics` (JSON `dimension_physics`) règle gravité de base
  (`DEFAULT_GRAVITY = (0, -11, 0)`), traînée, pression d'air (`getAirPressure`, courbe de Bézier en altitude).
  `BlockEntityPropeller.getScaledThrust()` multiplie déjà la poussée par cette pression : dans le vide, un
  rotor ne pousse plus, un moteur-fusée devra utiliser sa propre règle.
- **Chargement.** `ServerSubLevelContainer.addForceLoadTicket()` garde un sub-level chargé même loin du joueur
  (`SubLevelLoadingTicketType.COMMAND_FORCED`). C'est ce qu'il faut pour un vaisseau en transit.

## 2. Décisions d'architecture

### 2.1 Plusieurs planètes : une dimension par planète, un espace continu partagé

**Choix : une dimension Cubism par planète** (Overworld = planète de départ, puis `space_cubism:moon`,
`space_cubism:mars`, etc.), chacune un cube Cubism de taille propre, avec sa `SeamLayout`, son `CubeGravity`
et sa génération. **Plus une dimension de transit** `space_cubism:space` (cube Cubism minuscule ou vide :
pas de terrain, un `SeamLayout` factice ou absent) où vit le vaisseau entre deux planètes.

Pourquoi pas un seul monde étendu avec plusieurs cubes :

- Cubism suppose un cube par niveau : `SeamLayout` est dérivé du générateur d'un `ServerLevel`
  (`SeamLayout.of(ServerLevel)`), `CubeTime` et `CubeGravity` supposent un centre unique. Mettre deux cubes
  dans un même niveau demanderait de réécrire Cubism, ce que ce projet s'interdit pour l'instant.
- Distances réelles : deux cubes de rayon R séparés de D blocs dans un même niveau imposent de charger les
  chunks entre eux ; la région `SPACE` de Cubism existe justement pour ça (chunks vides), mais la gravité
  ne connaît qu'un centre.

Conséquence : **le vide sidéral est une vraie dimension**. Le joueur quitte la planète dans un vaisseau,
le vaisseau et ses occupants passent dans `space_cubism:space`, y voyagent pendant toute la durée réelle du
trajet (le joueur peut marcher dedans, dormir, attendre, piloter), puis le vaisseau approche la planète
d'arrivée et un « atterrissage » transfère le vaisseau + joueurs dans la dimension de la planète cible,
posé au-dessus de la face choisie, à la surface réelle.

Transfert : `ServerLevel` → `ServerPlayer.teleport()` pour les joueurs, et pour le sub-level Sable on ne peut
pas déplacer un sub-level d'un niveau à un autre (le plot appartient au `ServerSubLevelContainer` d'un
niveau). Le vaisseau est donc **désassemblé à l'entrée** (blocs + NBT écrits dans une entité ou un
`SavedData` « vaisseau en transit »), puis **réassemblé** par `SubLevelAssemblyHelper.assembleBlocks()` à
l'arrivée. Pendant le trajet dans `space_cubism:space`, le vaisseau reste un vrai sub-level physique :
on peut s'y déplacer, la gravité artificielle ou l'apesanteur s'appliquent. Ce découplage est le point le
plus délicat du projet ; il est isolé dans une classe `VesselTransfer`.

Alternative rejetée pour le J1 : rester dans la dimension de départ et simuler le trajet par une position
logique, puis téléporter. Elle évite le désassemblage mais ne donne pas d'espace continu à l'écran.

### 2.2 Distances et temps de trajet (valeurs par défaut, à valider)

Unité : 1 bloc Minecraft = 1 mètre (échelle Cubism/Sable). Vitesse maximale d'un vaisseau de croisière :
20 blocs/s (36 km/h), accélération ~2 blocs/s². Le voyage est réel, mais reste jouable.

| Trajet | Distance logique | Durée à vitesse max |
| --- | --- | --- |
| Surface → orbite (sortie de l'exosphère) | ~2 000 blocs | ~2 min |
| Lune (planète 1) | 50 000 blocs | ~40 min |
| Planète 2 | 150 000 blocs | ~2 h |
| Planète 3 | 400 000 blocs | ~5,5 h |

La distance est **logique** (une valeur dans les données de la planète), pas une distance mesurée dans un
monde infini : dans `space_cubism:space`, la position du vaisseau avance le long d'une trajectoire, et la
progression (`distance parcourue / distance totale`) déclenche l'arrivée. Le trajet peut être accéléré par
le temps de jeu (comme une « échelle de temps » configurable) si l'attente réelle est trop longue.
Un multijoueur n'est pas visé au J1.

### 2.3 Orbites : positions logiques + rendu dans le ciel, pas de rotation de monde

Bouger un cube dans un même niveau déplacerait ses chunks, casserait la sauvegarde et contredirait
`SeamLayout` (positions fixes). Donc :

- **Logique.** Un `SolarSystemData` (SavedData ou datapack JSON) donne pour chaque planète : rayon orbital,
  période (en ticks, échelle 1 jour = 24 000 ticks ou autre), phase, rayon du cube, gravité, atmosphère.
  La position angulaire à l'instant T est `phase + 2π * T / période`, calculée par le serveur et envoyée au
  client. Chaque planète reste dans sa propre dimension ; son orbite n'existe que dans ce modèle.
- **Visuel.** Depuis la surface de n'importe quelle planète, le ciel affiche le soleil (déjà géré par Cubism),
  les autres planètes comme des cubes colorés à leur position orbitale projetée (approximation : on affiche
  la direction héliocentrique, pas une vraie parallaxe depuis la surface), et une étoile de fond.
  Depuis l'espace, le ciel affiche toutes les planètes et le soleil.
- **Rendu.** On s'appuie sur le pipeline de `CubeSky`/`PlanetView` (shader `core/planet` et `core/space`)
  ou un rendu dédié ink/Veil si besoin ; pas de nouveau pipeline maison au J4.

### 2.4 Le vaisseau

- **Assemblage.** Blocs posés dans le monde, puis outil/action (conteneur `VesselAssembler`) qui appelle
  `SubLevelAssemblyHelper.assembleBlocks()` sur les blocs liés. Le vaisseau est un `ServerSubLevel` normal :
  il coule, roule, explose comme les structures Sable.
- **Propulsion.** Blocs maison :
  - `Thruster` (moteur-fusée) : directional, consomme un carburant, poussée indépendante de la pression d'air
    (contrairement au rotor Sable), mais proportionnelle au carburant et au throttle. Poussée appliquée par
    `QueuedForceGroup` (`ForceGroups.PROPULSION`) à la position du bloc, exactement comme
    `BlockEntitySubLevelPropellerActor`.
  - `FuelTank` : stocke le carburant (NBT/ capacité), peut être rempli.
  - `Gyro`/`ReactionWheel` : couple pour orienter le vaisseau (Sable a déjà `ReactionWheelManager`).
  - `Cockpit` : siège + contrôle du throttle et de l'orientation ; interface clavier quand le joueur est assis.
- **Décollage.** Sur une planète, `Thruster` pousse contre `CubeGravity` de la face locale (la composante de
  gravité de Sable est par dimension ; on ajoute la gravité Cubism aux sub-levels proches). Au-dessus de la
  face, la gravité de Cubism faiblit déjà (`CubeGravity.spacePull`) ; quand le vaisseau dépasse l'exosphère,
  on peut passer en gravité nulle et déclencher le transfert vers `space_cubism:space`.
- **Pilotage.** `Cockpit` : W/S poussée, souris ou A/D tangage/lacet, barre d'espace pour la montée
  verticale. En espace : pas d'atmosphère, pas de traînée (`DimensionPhysics` de l'espace : gravité 0,
  pression 0), poussée par impulsion continue.
- **Sas et oxygène.** Un bloc `AirLock` (porte étanche) sépare l'intérieur pressurisé de l'extérieur.
  L'intérieur d'un vaisseau respire si :
  - les coques sont étanches (test de flooding simple par volume fermé, ou volume déclaré par les blocs de
    coque au J5) ;
  - un `OxygenTank` / `Scrubber` fournit de l'air.
  Sinon la pression chute, et la décompression s'applique (voir 2.5).
- **Rendez-vous.** En espace, deux vaisseaux sont deux sub-levels du même `ServerLevel`. Un `DockingPort`
  (bloc) peut créer une contrainte Sable (`FixedConstraint`/`FreeConstraint`) entre deux vaisseaux proches,
  ou un simple accostage par collision.

### 2.5 Survie par environnement

Un `EnvironmentData` par dimension/planète (datapack ou code) :
- `oxygen` : 0 pour le vide, 1 pour une planète respirable, 0..1 pour les autres.
- `pressure` : kPa (0 dans l'espace, ~100 à la surface de la Terre).
- `temperature` : °C (courbe par altitude : froid en altitude, chaud au sol selon la planète).
- `gravity` : multiple de la gravité terrestre (0 dans l'espace, 1 sur Overworld, 0.38 sur Mars…).
- `radiation` : rads/s (0 pour l'instant, actif pour les planètes sans atmosphère).

Effets sur le joueur (`LivingEntity`/`ServerPlayer.tick`) :
- `oxygen` 0 et pas de combinaison/air → suffocation progressive (dégâts, puis mort).
- `pressure` sous 30 % → décompression : dégâts et projection si la combinaison n'est pas scellée.
- `temperature` extrême → dégâts de gel ou de brûlure (comme la poudre de neige / le feu).
- `radiation` → dégâts lents, cumul de dose.
- **Combinaison** : armure dédiée (casque, plastron, jambières, bottes) avec `oxygenCapacity`,
  `pressureResistance`, `temperatureRange`. Le casque + réservoir remplace la respiration.
- `Tank` portable : réserve d'air consommée dans le vide.
- Données sauvegardées par `SavedData` par joueur (air restant, dose de radiation).

### 2.6 Ambiance

- **Espace (`space_cubism:space`)** : pas de ciel Overworld, ciel noir étoilé, pas de météo, pas de nuages,
  brouillard nul au-delà de quelques chunks, soleil Cubism conservé pour la direction de la lumière.
- **Surface des planètes** : ciel Cubism existant, étoiles la nuit, autres planètes visibles comme cubes dans
  le ciel, brouillard et couleur de ciel par planète ; pas de changement à `CubeSky` au J1.
- **Changement de planète** : le brouillard et la couleur du ciel dépendent de la dimension cible ; la
  dimension de chaque planète porte ses propres `attributes` (`minecraft:visual/fog_color`, `sky_color`).

## 3. Jalons livrables

Chaque jalon est testable en jeu, avec un seul client Minecraft à la fois (XMX 4G max via `CUBISM_XMX`,
jamais 25651/25671/25681). Après chaque test : fermer le jeu, tuer `KnotClient` et `GradleDaemon`.
Chaque jalon est commité et poussé sur `PandaRouxGK/space-cubism`.

### J0 — Environnement (ce tour)
Dépôt `PandaRouxGK/space-cubism`, dossier `mods/space-cubism`, squelette Gradle/Fabric 26.4.1 vide, licence
MIT, ce plan. Pas de code de mod.

### J1 — Preuve de concept : deux planètes-cubes et un vaisseau Sable (FAIT, voir docs/J1-TEST.md)
- Mod `spacecubism` minimal : une dimension `space_cubism:luna` (cube Cubism, taille Tiny, génération
  reprise de Cubism) + une commande `/spacecubism tp <planete>` pour passer de l'Overworld à Luna et retour.
- Assemble un vaisseau de blocs Sable (outil ou commande), un `Thruster` qui pousse le sub-level, un
  `Cockpit` de base pour le piloter.
- **Test en jeu** : depuis la face UP de l'Overworld, décoller avec le vaisseau, monter au-dessus de la
  build height, passer dans `space_cubism:luna`, la gravité de Luna attire le vaisseau, atterrir sur sa face.
- Critère : le vaisseau atterrit sur Luna sans crash, la sauvegarde relit le vaisseau après redémarrage.

### J2 — Espace continu et trajet réel
- Dimension `space_cubism:space` (sans terrain, ciel noir étoilé, gravité 0, pression 0).
- `VesselTransfer` complet : désassemblage du vaisseau au départ, sauvegarde dans `SavedData`, traversée,
  réassemblage à l'arrivée.
- HUD de trajet (destination, distance restante, temps restant), accélération du temps configurable.
- **Test en jeu** : quitter Overworld, traverser vers Luna sur 50 000 blocs logiques (~40 min, accéléré),
  atterrir.

### J3 — Système solaire et orbites
- `SolarSystemData` JSON : soleil, 4 planètes (réglables), rayons orbitaux, périodes, phases.
- Positions calculées côté serveur, synchronisées au client.
- Rendu des planètes comme cubes dans le ciel depuis la surface et depuis l'espace.
- **Test en jeu** : depuis Overworld et depuis Luna, voir les autres planètes bouger dans le ciel sur une
  journée complète ; la position correspond à la formule.

### J4 — Survie : oxygène, pression, température, gravité, radiation
- `EnvironmentData` par planète + HUD (air, pression, température).
- Combinaison, réservoir d'air, oxygène dans le vaisseau (sas, coque), décompression, dégâts.
- Gravité par planète appliquée aux joueurs et aux sub-levels.
- **Test en jeu** : survivre sur Luna en combinaison, mourir sans ; sas étanche vs fuite ; gravité ressentie.

### J5 — Pilotage avancé, sas, accostage, ambiance
- HUD de vol complet, gyro, carburant consommable, ravitaillement.
- Accostage de deux vaisseaux, sas entre vaisseaux et planète.
- Ambiance : brouillard/couleur par planète, étoiles, absence de météo dans l'espace.
- **Test en jeu** : mission complète Overworld → orbite → Luna → retour, avec ravitaillement.

### J6 (optionnel) — Autres planètes, raffinements
Planètes additionnelles (Mars, Vénus, géante gazeuse, etc.), réglages de balancement, compatibilité optimisée.

## 4. Ce qui appartient à Killian / ce que je propose par défaut

**Validé par Killian le 23 décembre 2026 :**
- Nom, namespace `space_cubism`, Overworld + Luna, Mars, Vénus, dimensions `space_cubism:luna`, `mars`, `venus`, `space`.
- Attente réelle du trajet, avec une option d'accélération du temps.
- Survie complète dès le J4 : oxygène, pression, température, gravité, radiation, combinaison, sas et réservoirs.
- Planètes vues comme des cubes colorés, style Cubism, avec couleurs et brouillards par planète.

**Valeurs par défaut, modifiables plus tard :**
- Overworld + 3 planètes : `luna` (Tiny, 0 g, pas d'atmosphère), `mars` (Small, 0.38 g, atmosphère fine),
  `venus` (Small, 0.9 g, atmosphère dense, chaude). Dimensions `space_cubism:luna`, `mars`, `venus`.
- Dimensions supplémentaires : `space_cubism:space`.
- Distance max 400 000 blocs, vitesse max 20 blocs/s, accélération 2 blocs/s², attente réelle par défaut.
- Combinaison obligatoire hors planète respirable, radiation active au J4, carburant consommable.

## 5. Risques et limites pratiques

- **Sauvegarde d'un sub-level entre dimensions** : Sable ne déplace pas un sub-level d'un niveau à l'autre.
  Le désassemblage/réassemblage de `VesselTransfer` doit préserver l'intégralité des blocs, NBT, entités et
  inventaires. À tester tôt (J2).
- **Chargement** : les planètes ne sont chargées que dans leur dimension ; les chunks Cubism sont bornés par
  la taille du cube (un cube Large = 80 chunks de côté). Le vaisseau en transit est dans une dimension vide :
  coût mémoire faible. Ne pas précharger plusieurs planètes en même temps.
- **Mémoire** : un `ServerLevel` par planète = un `ServerChunkCache` chacun ; garder les dimensions de
  planètes petites (Tiny/Small) au J1-J4, et ne charger une dimension que quand un joueur ou un vaisseau y est.
- **Rendu** : les planètes distantes sont des cubes ; une planète de 1 000 000 blocs serait invisible ou
  posée sur le cube local. Le rendu du ciel utilise donc une échelle de distance arbitraire (unités du
  ciel), pas les coordonnées réelles.
- **Compatibilité** : Sodium/Iris avec Cubism fonctionnent ; le nouveau ciel de l'espace doit réutiliser les
  pipelines existants plutôt que d'en ajouter.
- **Limite de portée** : pas de multijoueur, pas de rotation physique des orbites, pas de vraie gravité
  newtonienne entre planètes au J1–J5.
