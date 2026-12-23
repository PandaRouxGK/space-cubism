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
  SHA-256 (J4 complet) : voir le récap du commit ; l'ancien jar était `e21dc17e…`.
- Recette : `./gradlew build` PASS.

## 6. Ce qui reste

- Tester la gravité lissée à deux clients (capturer `POC GRAVITY_CLIENT_REMOTE`) et sur un sub-level Sable en rotation.
- Rejouer l'atterrissage Luna sans atmosphère pour statuer sur le freinage sec à 67 m/s.
- J4 survie complète : `EnvironmentData` par planète, HUD air/pression/température, combinaison, réservoir d'air,
  sas/coque, décompression, radiation, gravité par planète sur les joueurs et sub-levels (au-delà de la seule
  orientation lissée), puis J5 pilotage/sas/accostage/ambiance.


## 7. Suite J4 — deux clients, Luna, air/oxygène

### 7.1 Gravité vue par l'autre joueur (serveur dédié, deux clients)

Serveur dédié sur `127.0.0.1:26017` (monde `spacej4run` copié, mods cubism/sable/fabric-api/space-cubism),
deux clients : `Dev` (instance `test/cubism-sable-2641`) et `Bob` (instance `test/cubism-sable-2641-b`,
port RPC 26004). Les deux sont téléportés sur Luna. `Dev` va au bord (`tp @s 650 60 0.5`).
Logs : `test/cubism-sable-2641/j4-server-two-clients.log`, `j4-client-b-remote.log`.

Serveur (`observers=2`) :

```
POC GRAVITY_SMOOTH player=Dev entity=54 up=(0.996, 0.092, 0.000) target=(0.999, 0.053, 0.000) remaining_angle=2.235 observers=2
POC GRAVITY_SMOOTH player=Dev entity=54 up=(0.996, 0.086, 0.000) target=(0.999, 0.053, 0.000) remaining_angle=1.877 observers=2
```

Client de Bob (autre joueur, `GRAVITY_CLIENT_REMOTE`) :

```
POC GRAVITY_CLIENT_REMOTE entity=54 up=(0.185, 0.983, 0.000) prev=(-, -, -)
POC GRAVITY_CLIENT_REMOTE entity=54 up=(0.353, 0.935, 0.000) prev=(0.185, 0.983, 0.000)
POC GRAVITY_CLIENT_REMOTE entity=54 up=(0.498, 0.867, 0.000) prev=(0.353, 0.935, 0.000)
POC GRAVITY_CLIENT_REMOTE entity=54 up=(0.618, 0.787, 0.000) prev=(0.498, 0.867, 0.000)
POC GRAVITY_CLIENT_REMOTE entity=54 up=(0.712, 0.702, 0.000) prev=(0.618, 0.787, 0.000)
POC GRAVITY_CLIENT_REMOTE entity=54 up=(0.785, 0.620, 0.000) prev=(0.712, 0.702, 0.000)
POC GRAVITY_CLIENT_REMOTE entity=54 up=(0.840, 0.543, 0.000) prev=(0.785, 0.620, 0.000)
POC GRAVITY_CLIENT_REMOTE entity=54 up=(0.881, 0.473, 0.000) prev=(0.840, 0.543, 0.000)
```

Bob reçoit donc la rotation progressive de Dev (entité 54), pas seulement Dev dans son propre log.
Limite : le cas sub-level Sable en rotation n'a pas été rejoué (pas de commande de couple ajoutée) ;
le chemin `getTrackingSubLevel` reste celui déjà branché dans `targetUp`.

### 7.2 Luna sans atmosphère : freinage final

Ajout d'une rétro-poussée finale (`VesselPoc.landingPhysicsTick`, même carburant du thruster) : sous 30 blocs
du sol et en descente, poussée opposée à la gravité, consommation `FUEL_PER_SECOND`, limitée par la poussée max.
Log `test/cubism-sable-2641/j4-luna.log` :

```
POC DESCEND tick=10 y=118.07 vy=-65.69 speed=65.69 rest=0.00 g=4.20 pressure=0.00
POC DESCEND tick=20 y=84.75 vy=-67.46 speed=67.46 rest=0.00 g=4.20 pressure=0.00
POC DESCEND tick=30 y=66.52 vy=0.00 speed=0.00 rest=5.00 g=4.20 pressure=0.00
...
POC LANDED dim=space_cubism:luna uuid=8b4c8245-c828-4d85-badc-e2f2acfb7ba9 same_uuid=true y=65.27 vy=-0.01 speed=0.01 mass=37.0 fuel=10182.70 ticks=196 result=PASS
```

L'impact sec à 67 m/s est corrigé : vitesse résiduelle **0,01 m/s** (même ordre que Mars/Vénus à 0,05 m/s),
vitesse conservée au transfert 64,02 → 64,02.

### 7.3 Tranche air et oxygène

- Items : `space_cubism:space_suit_helmet` (casque, à mettre en `armor.head`) et `space_cubism:oxygen_tank`
  (réserve, dans l'inventaire).
- `OxygenManager` : Luna, Mars, Vénus et espace sont sans air respirable. Sans casque ET réserve : l'air baisse
  de 20/s (200 max, 10 s), puis 4 dégâts (2 cœurs) toutes les 2 s avec le message
  « Oxygène épuisé ! Mettez un casque spatial et une réserve d'oxygène. ». Avec casque + réserve : air remis à
  200 et aucun dégât. Overworld : air respirable, pas de dégât. Air sauvegardé dans `space_cubism_oxygen.nbt`.
- HUD client : barre texte dans l'action bar (ex. `Oxygène [██████████] 100% (casque + réserve)` ou
  `Oxygène [░░░░░░░░░░] 0% (DANGER : casque et réserve requis)`), alimentée par `OxygenPayload` (toutes les 10 ticks).
- Commandes : `/spacecubism oxygen` (état) et `/spacecubism oxygen fill` (remplit l'air).
- Preuve serveur + client (serveur dédié, `Dev` sur Luna en survie, `j4-server-two-clients.log`, `j4-client-a-hud.log`) :

```
POC OXYGEN player=Dev dim=space_cubism:luna air=60 ... hp=20.0 state=DRAIN
POC OXYGEN player=Dev dim=space_cubism:luna air=0 ... hp=14.500001 state=EMPTY
POC OXYGEN_HURT player=Dev dim=space_cubism:luna air=0 damage=4.0 hurt=true hp=11.000001
POC OXYGEN_HURT ... hp=7.500002
POC OXYGEN_HURT ... hp=3.500002
POC OXYGEN_HURT ... hp=0.5000019
 ```

 Avec casque + réserve :

```
POC OXYGEN player=Dev dim=space_cubism:luna air=200 max=200 protected=true hazardous=true helmet=true tank=true hp=20.0 state=PROTECTED
POC OXYGEN_HUD player=Dev air=200 max=200 protected=true hazardous=true text=Oxygène [██████████] 100% (casque + réserve)
```

Captures : [oxygen-hud-danger.png](oxygen-hud-danger.png) (air 0 %, HUD danger et messages) et
[oxygen-hud-protected.png](oxygen-hud-protected.png) (100 %, casque + réserve, PV pleins).
Limites de la tranche : la réserve n'est pas encore consommée (elle sert de condition de survie), un seul
casque requis, Overworld seul testé comme air respirable, Mars non rejoué, température/pression/radiation/sas à venir.
