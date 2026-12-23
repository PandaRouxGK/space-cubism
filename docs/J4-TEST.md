# Test J4 — gravité lissée, aide machines/EMI, quêtes, orbites, atterrissages

Instance isolée `test/cubism-sable-2641` (port 26003, XMX 4G via `CUBISM_XMX`, Vulkan, un jeu à la fois).
Logs de preuve : `test/cubism-sable-2641/j4-mars-venus.log`, `j4-final.log`, `j4-success.log`.
Le dépôt de test n'est pas versionné ici ; les extraits utiles sont cités ci-dessous.

## 1. Atterrissages Mars puis Vénus (rejeu `/tmp/j4-run.py`)

Monde neuf Space Cubism, vaisseau réel, transferts réels `overworld -> space -> mars/venus`.

- Mars : `POC LANDED dim=space_cubism:mars uuid=... same_uuid=true y=47.53 vy=0.05 speed=0.05 mass=37.0 fuel=8776.31 ticks=102 result=PASS`.
  `POC VELOCITY_CONSERVED dim=space_cubism:mars before=32.08 mapped=32.08 same_magnitude=true`.
- Vénus : `POC LANDED dim=space_cubism:venus uuid=... same_uuid=true y=47.53 vy=0.05 speed=0.05 mass=37.0 fuel=3362.51 ticks=272 result=PASS`.
  `POC VELOCITY_CONSERVED dim=space_cubism:venus before=45.41 mapped=45.41 same_magnitude=true`, `g=8.90`, `pressure=1.29`.
- Vitesse résiduelle à l'impact : **0,05 m/s** sur Mars et Vénus. L'atterrissage sec à 67 m/s n'apparaît plus sur
  ces deux planètes (traînée atmosphérique + freinage final : Vénus passe de 4,75 m/s à 0,05 m/s au contact).
  Luna, sans atmosphère, garde son freinage sec : non rejoué ici.

## 2. Gravité lissée (un client)

Correction : dans la région `SPACE` de Cubism, la cible utilise maintenant `layout.cubeOffset(SPACE, x, y, z)`
puis `gravity.spacePull`, avec repli vers le centre du cube. Avant, `spacePull` recevait `x ≈ -9 999 349` et
renvoyait `(0,1,0)`.

Test : `/spacecubism tp luna` puis `tp @s 650 60 0.5` (bord de la face, région espace, direction cible penchée).
Logs serveur (`j4-final.log`) :

```
POC GRAVITY_SMOOTH player=Dev entity=953 up=(0.000, 1.000, 0.000) target=(0.000, 1.000, 0.000) remaining_angle=0.000
POC GRAVITY_SMOOTH player=Dev entity=953 up=(0.185, 0.983, 0.000) target=(0.999, 0.054, 0.000) remaining_angle=76.261
POC GRAVITY_SMOOTH player=Dev entity=953 up=(0.353, 0.935, 0.000) target=(0.999, 0.054, 0.000) remaining_angle=66.222
POC GRAVITY_SMOOTH player=Dev entity=953 up=(0.498, 0.867, 0.000) target=(0.999, 0.054, 0.000) remaining_angle=57.027
POC GRAVITY_SMOOTH player=Dev entity=953 up=(0.618, 0.787, 0.000) target=(0.999, 0.054, 0.000) remaining_angle=48.789
POC GRAVITY_SMOOTH player=Dev entity=953 up=(0.712, 0.702, 0.000) target=(0.999, 0.054, 0.000) remaining_angle=41.533
...
POC GRAVITY_SMOOTH player=Dev entity=953 up=(0.997, 0.073, 0.000) target=(0.999, 0.053, 0.000) remaining_angle=1.122
```

- La direction change progressivement, tick par tick, de `(0,1,0)` vers `(0.999, 0.054, 0)` : ~76° puis 66°, 57°,
  48°, 41°… jusqu'à 1°. Ce n'est plus un saut de 90°.
- Le client reçoit la même série via `GravityFramePayload` (delta par tick visible) :
  `POC GRAVITY_CLIENT entity=953 up=(0.498, 0.867, 0.000) prev=(0.353, 0.935, 0.000)`, puis
  `up=(0.618, 0.787, 0.000) prev=(0.498, 0.867, 0.000)`, etc.
- Diffusion aux autres joueurs : le serveur envoie chaque trame à tous les joueurs
  (`for (ServerPlayer observer : server.getPlayerList().getPlayers()) ServerPlayNetworking.send(...)`), et le
  client journalise `POC GRAVITY_CLIENT_REMOTE` pour un joueur distant. Le champ `observers={}` du log de test
  était vide à cause d'un argument manquant ; il est corrigé (nombre de joueurs) dans le jar final.
- Limite : un seul client dans ce test, donc `GRAVITY_CLIENT_REMOTE` n'a pas pu être capturé en direct.
- Le cas sub-level Sable (up du sub-level suivi par `getTrackingSubLevel`) reste branché dans `targetUp` mais n'a
  pas été rejoué ici.

## 3. Aide machines et EMI

EMI officiel installé : `jars-26.4/emi-2.0.0+26.4.1+fabric.jar` copié dans `test/cubism-sable-2641/mods`.
`fabric.mod.json` déclare `"emi": ["dev.spacecubism.EmiHelpPlugin"]`.

- Au démarrage : `POC HELP_EMI registered=true machines=4`.
- `/spacecubism help` : `POC HELP_LIST path=EMI_PLUGIN machines=4`.
- `/spacecubism help <machine>` ouvre la catégorie EMI de la machine côté client (`OpenHelpPayload`), en plus du
  texte dans le chat. Les 4 machines et 8 recettes sont enregistrées et ouvertes :
  - `thruster` : `space_cubism:help/thruster` (assemble_ship, burn_fuel)
  - `fuel_refinery` : `space_cubism:help/fuel_refinery` (refine_fuel, heavy_fuel)
  - `oxygen_generator` : `space_cubism:help/oxygen_generator` (ice_to_oxygen, electrolysis)
  - `centrifuge` : `space_cubism:help/centrifuge` (sift_regolith, sift_mars_rock)
- Capture EMI : [emi-help.png](emi-help.png) — écran EMI ouvert sur la catégorie Thruster, 2 recettes visibles
  (entrées Block de fer + Thruster ; carburant → poussée). Autre capture : [emi-centrifuge.png](emi-centrifuge.png).

## 4. Orbites et quêtes (déjà validés, rejoués avant J4)

- Orbite : Luna attendu 0,60° mesuré 0,60° PASS ; Mars 0,12°/0,12° PASS ; Vénus 0,03°/0,03° PASS ; rayons constants.
- Quêtes : `daily_launch` progression 1/1, complétion, `time add 24000` → `POC QUEST_RESET old_key=1 new_key=2
  old_progress=1`, listes DAILY/WEEKLY.

## 5. Livraison

- Jar : `mods/space-cubism/build/libs/space-cubism-0.1.0.jar`
  SHA-256 : `e21dc17ef7925bc970e18424754eeb1cd8ed203249b641ee06a0aefae0214814`
- Recette : `./gradlew build` PASS.

## 6. Ce qui reste

- Tester la gravité lissée à deux clients (capturer `POC GRAVITY_CLIENT_REMOTE`) et sur un sub-level Sable en rotation.
- Rejouer l'atterrissage Luna sans atmosphère pour statuer sur le freinage sec à 67 m/s.
- J4 survie complète : `EnvironmentData` par planète, HUD air/pression/température, combinaison, réservoir d'air,
  sas/coque, décompression, radiation, gravité par planète sur les joueurs et sub-levels (au-delà de la seule
  orientation lissée), puis J5 pilotage/sas/accostage/ambiance.
