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


## 8. Suite J4 — réserve consommable, Mars, température et pression

Tests sur serveur dédié (monde `spacej4run`, port 26017) avec un seul client `Dev` (instance
`test/cubism-sable-2641`). Logs : `test/cubism-sable-2641/j4-suite-server.log`, `j4-suite-client.log`.
Aucun test à deux clients dans cette suite (consigne RAM respectée).

### 8.1 Réserve d'oxygène consommable et générateur d'oxygène

- `oxygen_tank` a une durabilité de 300 (`TANK_MAX`). Sous casque, en milieu sans air, la réserve se vide de
  20/s (15 s). À 0 elle ne protège plus : l'air baisse, puis les dégâts arrivent.
- Bloc `space_cubism:oxygen_generator` : clic droit avec une réserve dans l'inventaire et 1 Glace : la réserve
  revient à 300/300 et la Glace est consommée (`POC OXYGEN_REFILL ... ice_consumed=true`).
- Le HUD affiche la réserve réelle (`Réserve [███░░] 60%`) alimentée par `OxygenPayload` (tank_charge/tank_max).
- Cycle prouvé (`j4-suite-server.log`) :

```
POC OXYGEN player=Dev dim=space_cubism:luna air=200 ... protected=true ... charge=300/300 hp=20.0 state=PROTECTED
POC OXYGEN player=Dev dim=space_cubism:luna air=200 ... protected=true ... charge=60/300 ... state=PROTECTED
POC OXYGEN_TANK_EMPTY player=Dev charge=0 max=300
POC OXYGEN player=Dev dim=space_cubism:luna air=160 ... protected=false ... charge=0/300 hp=20.0 state=DRAIN
POC OXYGEN_HURT player=Dev dim=space_cubism:luna air=0 damage=4.0 hurt=true hp=7.500001
POC OXYGEN_REFILL player=Dev charge=300 max=300 ice_consumed=true
POC OXYGEN player=Dev dim=space_cubism:luna air=200 ... protected=true ... charge=40/300 hp=20.0 state=PROTECTED
```

Captures : [oxygen-reserve-mid.png](oxygen-reserve-mid.png) (réserve en baisse),
[oxygen-reserve-empty.png](oxygen-reserve-empty.png) (réserve 0 %, air en baisse), [oxygen-reserve-refilled.png](oxygen-reserve-refilled.png).
Le HUD client suit la réserve : `Oxygène [...] 90% | Réserve [░░░░░░░░░░] 0% ...` puis `Réserve [██████████] 100%`.

### 8.2 Mars : atterrissage et air/oxygène

- Atterrissage rejoué : `POC LANDED dim=space_cubism:mars ... y=47.53 vy=0.05 speed=0.05 ... result=PASS`,
  `POC VELOCITY_CONSERVED dim=space_cubism:mars before=28.98 mapped=28.98 same_magnitude=true`.
- Air/oxygène sur Mars (même code `hazardous`, température -60 °C, pression 0.02 atm) :

```
POC ENV player=Dev dim=space_cubism:mars temp_c=-60 pressure_milli=20 thermal_protected=true ... cold_hazard=false
POC OXYGEN player=Dev dim=space_cubism:mars air=20 ... helmet=false tank=false charge=0/300 hp=20.0 state=DRAIN
POC OXYGEN player=Dev dim=space_cubism:mars air=0 ... state=EMPTY
POC OXYGEN_HURT player=Dev dim=space_cubism:mars air=0 damage=4.0 hurt=true hp=7.333335
POC OXYGEN_HURT player=Dev dim=space_cubism:mars air=0 damage=4.0 hurt=true hp=1.3333349
POC OXYGEN_HURT player=Dev dim=space_cubism:mars air=0 damage=4.0 hurt=true hp=0.0
```

Captures : [mars-oxygen-protected.png](mars-oxygen-protected.png) et [mars-oxygen-danger.png](mars-oxygen-danger.png).

### 8.3 Température et pression

Seuils lisibles (`EnvironmentManager`) : froid si température ≤ -40 °C ; pression mortelle si > 1,05 atm.
Luna : -130 °C, 0 atm. Mars : -60 °C, 0,02 atm. Vénus : 460 °C, 1,29 atm. Overworld : 15 °C, 1,00 atm.

- **Luna, froid** : sans `thermal_insulation` (slot jambes ou inventaire), 2 dégâts toutes les 2 s après 3 s
  d'exposition, message « Froid extrême (-130 °C) : portez l'isolation thermique. ».
  Preuve : `POC ENV_COLD_HURT player=Dev dim=space_cubism:luna temp_c=-130 damage=2.0 hurt=true hp=13.499998 thermal=false`
  puis HP 12,5, 10,5. Avec l'isolation : `thermal_protected=true cold_hazard=false`, aucun `ENV_COLD_HURT`.
  Captures : [luna-cold-danger.png](luna-cold-danger.png), [luna-cold-protected.png](luna-cold-protected.png).
- **Vénus, pression** : sans `reinforced_suit` (slot poitrine ou inventaire), 6 dégâts par seconde, message
  « Pression mortelle (1.29 atm) : portez la combinaison renforcée. ». Mort en 4 s :
  `POC ENV_PRESSURE_HURT player=Dev dim=space_cubism:venus pressure_milli=1290 damage=6.0 hurt=true hp=14.0 reinforced=false`
  puis 9,5 → 4,3 → 0. Avec la combinaison renforcée : `pressure_protected=true pressure_hazard=false`, HP 20 stable.
  Captures : [venus-pressure-danger.png](venus-pressure-danger.png),
  [venus-pressure-protected.png](venus-pressure-protected.png).
- HUD : `T -130°C | P 0.00 atm (froid : isolation requise)` / `(isolé)`, `T 460°C | P 1.29 atm (pression : combinaison renforcée requise)` / `(combinaison renforcée)`, journalisé `POC ENV_HUD`.
- Limites : pas de dégât de chaleur sur Vénus dans cette tranche (seule la pression y agit), pas de dégât de
  basse pression sur Mars, pas de radiation ni de sas, la réserve d'oxygène continue de se vider sous casque
  même en créatif.

### 8.4 Sub-level Sable en rotation

Non fait : aucune commande de couple n'a été ajoutée et le chemin `getTrackingSubLevel` de `targetUp` reste
non prouvé en jeu. À garder dans le reste.


## 9. Suite J4 — chaleur, basse pression, radiation, équilibrage

Serveur dédié (monde `spacej4run`, port 26017), un seul client `Dev`. Logs :
`test/cubism-sable-2641/j4-suite2-server.log`, `j4-suite2-server-a.log`, `j4-suite2-client.log`.
Protections par cas : `heat_shield` (chaleur), `reinforced_suit` (pression haute et basse),
`rad_shield` (radiation), `thermal_insulation` (froid). Seuils : chaud ≥ 100 °C, basse pression < 0,05 atm,
radiation critique ≥ 100 mSv. La dose de radiation repart de 0 au changement de dimension (non sauvegardée).

### 9.1 Chaleur Vénus

- Vénus : 460 °C, 1,29 atm. Avec `reinforced_suit` mais sans `heat_shield` (pression isolée, seule la chaleur agit) :
  - à 3 s : fatigue (`Slowness 4 s`), message « Chaleur extrême (460 °C) : la fatigue vous gagne. Portez un bouclier thermique. »,
    `POC ENV_HEAT_FATIGUE player=Dev dim=space_cubism:venus temp_c=460 exposure=60 hp=20.0 heat_protected=false` ;
  - dès 6 s : 4 dégâts toutes les 2 s, message « Chaleur mortelle (460 °C) : portez un bouclier thermique. »,
    `POC ENV_HEAT_HURT ... damage=4.0 hurt=true hp=16.0 heat_protected=false`, HP 16 → 14,5 → 11,3 → 7,5 → 3,5 → 0,5 → 0 (mort en ~15 s).
- Avec `heat_shield` : `heat_protected=true heat_hazard=false`, HP 20 stable, aucun `ENV_HEAT_HURT` avec `heat_protected=true`.
- HUD : `(chaleur : bouclier thermique requis)` puis `(bouclier thermique)`. Captures :
  [venus-heat-danger.png](venus-heat-danger.png), [venus-heat-protected.png](venus-heat-protected.png).

### 9.2 Basse pression Mars

- Mars : 0,02 atm (< 0,05 atm). Sans `reinforced_suit`, avec casque, réserve et isolation au froid :
  - respiration plus courte : l'air se vide deux fois plus vite (40/s, 5 s au lieu de 10 s) ;
  - dépression : 1 dégât toutes les 2 s après 4 s, message « Basse pression (0.02 atm) : portez la combinaison renforcée. »,
    `POC ENV_LOWPRESSURE_HURT player=Dev dim=space_cubism:mars pressure_milli=20 damage=1.0 hurt=true hp=... reinforced=false`.
  - Note : pendant ce test la radiation de Mars (100 mSv, §9.3) ajoutait ses propres dégâts ; les deux effets sont indépendants.
- Avec `reinforced_suit` : `pressure_protected=true low_pressure_hazard=false`, HP 20, air 200 stable (pas de double drain),
  aucun `ENV_LOWPRESSURE_HURT` avec `reinforced=true` ; le HUD affiche `(combinaison renforcée)`.
- Captures : [mars-lowpressure-danger.png](mars-lowpressure-danger.png), [mars-lowpressure-protected.png](mars-lowpressure-protected.png).

### 9.3 Radiation Luna et Mars (tranche séparée)

- Fond de radiation indépendant de la température et de la pression : +5 mSv/s sans `rad_shield` sur Luna et Mars,
  dose critique à 100 mSv (20 s), puis 2 dégâts toutes les 2 s avec message « Radiation critique (100 mSv) : portez un
  bouclier anti-radiations. ». Compteur HUD `Rad X mSv` et mention `(radiations : bouclier anti-radiations requis)` / `(radioprotégé)`.
- Luna sans `rad_shield` (casque, réserve, isolation au froid) : `POC ENV_RAD ... dose_milli=40 ... hazard=true` → 100,
  puis `POC ENV_RAD_HURT player=Dev dim=space_cubism:luna dose_milli=100 damage=2.0 hurt=true hp=9.0 rad_protected=false`,
  HP 9 → 7 → 5 → 1 → 0 (mort).
- Luna avec `rad_shield` : `POC ENV_RAD ... dose_milli=0 limit_milli=100 radioactive=true rad_protected=true hazard=false`,
  dose reste à 0, HP 20, aucun `ENV_RAD_HURT` avec `rad_protected=true`.
- Captures : [luna-radiation-rise.png](luna-radiation-rise.png), [luna-radiation-danger.png](luna-radiation-danger.png),
  [luna-radiation-protected.png](luna-radiation-protected.png).
- Limite : seule la combinaison `rad_shield` protège. Un abri par blocs (toit) n'est pas encore testé ni implémenté.

### 9.4 Équilibrage de la réserve hors créatif

- Capacité 1500 (`TANK_MAX`), consommation 5/s en survie/aventure : **300 s = 5 minutes** de protection sous casque.
- En créatif la réserve ne se vide pas : `POC OXYGEN_HUD player=Dev ... tank_charge=1500 tank_max=1500` encore plein
  après ~15 s sous casque sur Luna (créatif).
- En survie : `tank_charge=1400/1500` 20 s après le passage en survie (100 unités / 20 s = 5/s, cohérent avec 300 s).
- Air inchangé (200, 10 s pour se vider) ; sur Mars sans combinaison renforcée, 5 s.
- Recharge au générateur d'oxygène inchangée : 1 Glace → 1500/1500.

### 9.5 Reste

- Sas et gravité du sub-level Sable : non traités dans cette suite (à faire après).
- Radiation : abri par blocs non implémenté ; dose non persistée entre reconnexions.


## 10. Suite J4 — radiation persistante, abri, sas, HUD

Serveur dédié (monde `spacej4run`, port 26017), un seul client `Dev`. Logs :
`test/cubism-sable-2641/j4-suite3-server.log`, `j4-suite3-server-a.log`, `j4-suite3-client.log`.

### 10.1 Radiation persistante

- Dose par joueur (UUID) sauvegardée dans `world/space_cubism_radiation.nbt` : sauvegarde toutes les 10 s et
  à la déconnexion (`POC ENV_RAD_SAVED player=Dev dose_milli=100`), chargement au démarrage du serveur
  (`POC ENV_RAD_LOADED players=1`). Plus aucune remise à zéro au changement de dimension.
- Preuve reprise après redémarrage serveur + reconnexion : `POC ENV_RAD_LOADED players=1`, puis à la reconnexion
  `POC ENV_RAD player=Dev dim=minecraft:overworld dose_milli=100` (valeur conservée).
- Preuve changement de dimension : Luna dose 100 → `spacecubism tp mars` → `POC ENV_RAD player=Dev dim=space_cubism:mars dose_milli=100`
  (pas de remise à zéro).
- Débit : +2 mSv/s sans protection (50 s pour atteindre 100 mSv), seuil et dégâts inchangés.

### 10.2 Abri par blocs

- `EnvironmentManager.isSheltered` : plafond en bloc plein au-dessus (≤ 8 blocs) et mur solide dans les 4 directions
  horizontales (≤ 5 blocs). Sous abri, la dose ne monte plus ; le HUD affiche `(abrité)` sur Luna/Mars.
- Preuve en jeu : dehors sur Luna, `POC ENV_RAD ... dose_milli=35 ... sheltered=false`, puis 40, ... 90 ;
  dans une pièce fermée en pierre : `sheltered=true`, la dose reste bloquée à `dose_milli=90` pendant toute la mesure.
- Captures : [rad-outside.png](rad-outside.png), [rad-sheltered.png](rad-sheltered.png).

### 10.3 Sas (scénario complet)

- Bloc `space_cubism:airlock_controller` : clic droit pour basculer l'état `powered` (texture fer / lapis), message
  chat « Sas pressurisé. Vous pouvez retirer le casque dans la pièce. » / « Sas dépressurisé. Remettez le casque avant de sortir. »,
  log `POC AIRLOCK player=Dev pos=11, 47, 1 pressurized=true sheltered=true`.
- Une pièce fermée (abri) avec un contrôleur allumé à ≤ 8 blocs est pressurisée : tous les dangers d'environnement
  (froid, chaleur, pression, basse pression, radiation) sont suspendus et l'air est respirable (aucune consommation de
  réserve). HUD : `(sas pressurisé)`.
- Scénario joué (pièce en pierre sur Luna) :
  1. Entrer dans la pièce : `sheltered=true`, dose stable.
  2. Clic droit sur le contrôleur : `POC AIRLOCK ... pressurized=true sheltered=true` (capture `sas-on.png`).
  3. Retirer le casque et l'isolation au froid : `POC OXYGEN ... air=200 max=200 protected=false hazardous=false helmet=false tank=true charge=1500/1500 hp=20.0 state=SAFE_AIR`,
     `POC ENV ... temp_c=-130 ... thermal_protected=false ... cold_hazard=false ... pressurized=true`,
     `POC ENV_RAD ... dose_milli=90 ... hazard=false sheltered=true pressurized=true`. HP 20, capture `sas-nohelmet.png`.
  4. Sortir à l'extérieur : `POC ENV ... cold_hazard=true ... pressurized=false sheltered=false`,
     `POC OXYGEN ... air=0 ... protected=false hazardous=true helmet=false state=EMPTY`, `POC ENV_COLD_HURT ... damage=2.0`,
     `POC OXYGEN_HURT ... hurt=true`. Captures : `sas-exit-danger.png` (HUD danger).
- Limite : le sas est un état logique sur le contrôleur (pas de porte animée ni de cycle fermeture automatique) ;
  la pièce est une pièce fermée simple en blocs pleins.

### 10.4 Vérification HUD

- Correction « plus de mention basse pression sur Luna ni dans l'espace » vérifiée en jeu :
  - Luna : `... | T -130°C | P 0.00 atm | Rad 90 mSv (abrité)` — aucune mention basse pression ;
  - espace : `... | T -270°C | P 0.00 atm | Rad 100 mSv (froid : isolation requise)` — aucune mention basse pression ;
  - Mars garde la mention : `T -60°C | P 0.02 atm` (30 lignes HUD, toutes sur Mars).
- Ajouts après test : `(abrité)` ne s'affiche que dans les dimensions radioactives (vérifié dans l'espace : absent) ;
  en sas pressurisé, les mentions d'équipement d'environnement sont masquées (reste `(sas pressurisé)`).
  Ce dernier masquage n'a pas été rejoué en jeu après le build final.

### 10.5 Reste pour J5

- Gravité du sub-level Sable en rotation (non commencée).
- Sas : porte animée / fermeture automatique, volume fermé plus robuste, éventuel son ou coût.
- Radiation : dose plafonnée à 100 mSv sans traitement ni décroissance ; persistance testée après redémarrage serveur.
- Chaleur/basse pression : pas de dégât de chaleur sur Vénus hors `heat_shield` pour l'instant, pas d'effet de
  traitement médical.


## 11. Suite J4 — gravité navire Sable (tentative), radiation qui décroît, traitement, non-régression

### 11.1 Gravité du sub-level Sable en rotation — NON PROUVÉ (voir §12.1 pour la preuve J5)

- Le chemin existe déjà dans `PlayerGravity.targetUp` : `Sable.HELPER.getTrackingSubLevel(player)` puis
  `subLevel.logicalPose().orientation().transform(0,1,0)` ; `GravityFramePayload` est envoyé à tous les joueurs
  (local et observateur) à chaque changement.
- Ajouts de test : `/spacecubism board` (téléporte le joueur sur le navire le plus proche) et
  `/spacecubism spin <deg/s>` (rotation forcée du sub-level autour de l'axe X), logs `POC SPIN_SET`/`POC SPIN`.
- Résultat en jeu : le navire tourne très peu (`POC SPIN ... up=(0.00, 1.00, 0.03)`, bloqué à 0,03) ; le joueur
  n'a pas été détecté comme posé sur le navire en rotation (`POC GRAVITY_SMOOTH target=(0,1,0)` inchangé) et est
  mort pendant l'essai. Aucun `POC GRAVITY_SMOOTH` ni `POC GRAVITY_CLIENT` avec un `up` incliné n'a été obtenu.
- `POC GRAVITY_CLIENT_REMOTE` non capturé : un seul client autorisé pendant que 2 clients d'autres chats tournent.
- Version la plus simple proposée : refaire l'essai dans un monde plat dédié, avec 2 clients quand un créneau RAM
  est libre, et faire tourner le sub-level avec la commande Sable officielle (`/sable physics rotation ...`) ou
  via `RigidBodyHandle.applyTorqueImpulse` ; le réseau n'est pas le coût limitant (un petit paquet par joueur et
  par changement de direction).
- Capture de l'essai : [sable-gravity-unproven.png](sable-gravity-unproven.png). Logs : `test/cubism-sable-2641/j4-suite4-server.log`.

### 11.2 Radiation : décroissance et traitement

- Hors dimension radioactive (Overworld), la dose baisse de 1 mSv/s : preuve
  `POC ENV_RAD ... dim=minecraft:overworld` : dose 62 → 61 → 60 → 59 → 58 → 57 → 56 → 55 (1/s).
- Nouveau traitement : `space_cubism:antirad_shot` (« Anti-Radiation Shot »), consommable, clic droit :
  retire 50 mSv, message chat, log `POC ENV_RAD_TREAT`.
  - Une seule recette (shapeless) : 1 Glowstone Dust + 1 Ice + 1 Glass Bottle → 1 Anti-Radiation Shot
    (`data/space_cubism/recipe/antirad_shot.json`).
  - Preuve en jeu (survie, Overworld) : `POC ENV_RAD_TREAT player=Dev dim=minecraft:overworld before_milli=51 after_milli=1`,
    l'inventaire passe de 2 à 1 exemplaire.
  - Log résumé : `test/cubism-sable-2641/j4-suite4-decay-server.log`.

### 11.3 Non-régression avant J5 — partielle

- Rejoué dans cette suite : radiation (décroissance + traitement ci-dessus), HUD Overworld (aucune mention
  anormale), gravité planétaire non touchée.
- Non rejoués dans cette suite (code inchangé depuis les preuves des §8 à §10, à revalider en passe courte au
  début de J5) : atterrissages Luna/Mars/Vénus, air/oxygène, froid Luna, pression Vénus, sas.
- Preuves antérieures toujours disponibles : `j4-suite-server.log` (§8), `j4-suite2-server*.log` (§9),
  `j4-suite3-server*.log` (§10).

### 11.4 Reste avant J5

- Gravitée sub-level Sable en rotation : preuve en jeu à obtenir (voir §11.1).
- Passe de non-régression complète : atterrissages Luna/Mars/Vénus, air/oxygène, froid, pression, sas, HUD.
- Recette du traitement anti-radiations non testée en établi (fichier de recette présent).

## 12. Suite J5-1/J5-2 — gravité navire en rotation, non-régression, recette en établi

Essai : serveur dédié port 26017, un client `Dev` (XMX 4G, `CUBISM_XMX=4G`), instance `test/cubism-sable-2641`.
Logs : `test/cubism-sable-2641/j5-regression-server.log`, `j5-regression-client.log`.

### 12.1 Gravité navire Sable en rotation — PROUVÉ (monde vide `space_cubism:space`)

- Navire assemblé une fois (`POC ASSEMBLED ... uuid=81f4f663-... blocks=10 thruster=0,102,5 fuel=12000 mass=37`),
  joueur posé via `/spacecubism board` (`POC BOARD ... pos=(0.5,101.53,5.5)`).
- Rotation réelle par couple `RigidBodyHandle.applyTorqueImpulse` borné (axe X, consigne 10°/s) via
  `/spacecubism spin 10`, aucune téléportation de rotation.
- `POC SPIN` : `up` tourne de façon stable, ex. `(0.00,0.69,0.72)` → `(0.00,0.56,0.83)` ... → `(0.00,-0.53,0.85)`,
  `omega=(0.16,0,0)` (`target_omega_x=0.17`).
- Détection joueur sur le navire : `POC GRAVITY_TRACK player=Dev entity=114 sublevel=81f4f663-... tracking=true pos=(1.100,103.031,6.132)`.
- `up` suit la rotation côté serveur pendant `tracking=true` :
  `POC GRAVITY_SMOOTH player=Dev entity=114 up=(0.000,0.997,0.080) target=(0.000,0.873,0.488) remaining_angle=24.680 observers=1`
  → `up=(0.000,0.989,0.148)` → `up=(0.000,0.978,0.207)`.
- Côté client : `POC GRAVITY_CLIENT entity=114 up=(0.000,0.997,0.080) prev=(0.000,1.000,0.000)`
  → `up=(0.000,0.989,0.148)` → `up=(0.000,0.978,0.207)`.
- Limite : le joueur glisse et tombe du navire après ~1 s de rotation (`tracking` repasse à `false`). Essai en
  créatif sans dégâts d'environnement. `POC GRAVITY_CLIENT_REMOTE` non capturé : un seul client autorisé
  (2 clients d'autres chats actifs, pas de créneau RAM sûr pour un 2e client 4G) ; le chemin distant reste couvert par §7.
- Capture : [sable-gravity-rotating.png](sable-gravity-rotating.png).

### 12.2 Non-régression courte — rejouée

- Atterrissages : `POC LANDED dim=space_cubism:luna ... y=48.35 ... result=PASS` (00:52:24),
  `mars ... y=49.53 ... result=PASS` (00:53:48), `venus ... y=49.53 ... result=PASS` (00:54:17), `same_uuid=true`.
- Air/oxygène sans casque (Luna, survie) : `POC OXYGEN ... air=0 ... protected=false hazardous=true helmet=false ... state=EMPTY` ;
  avec casque + réserve : `protected=true ... charge=1500/1500 ... state=PROTECTED`.
- Froid Luna : sans isolation `POC ENV ... temp_c=-130 ... thermal_protected=false cold_hazard=true` et
  `POC ENV_COLD_HURT ... damage=2.0 thermal=false` ; avec isolation `thermal_protected=true cold_hazard=false`.
- Mars : `POC ENV ... dim=space_cubism:mars temp_c=-60 pressure_milli=20 ... pressure_protected=false` (sans combinaison
  renforcée) ; avec `reinforced_suit` `pressure_protected=true pressure_hazard=false`.
- Vénus sans équipement (survie) : `POC ENV ... temp_c=460 pressure_milli=1290 ... heat_hazard=true pressure_hazard=true` ;
  avec `heat_shield` + `reinforced_suit` : `heat_protected=true pressure_protected=true heat_hazard=false pressure_hazard=false`.
- Radiation : sans `rad_shield` sur Luna `POC ENV_RAD ... dose_milli=27 ... rad_protected=false hazard=true` → 29 → 31 ;
  avec `rad_shield` `dose_milli=38 ... rad_protected=true hazard=false`.
- Sas : `POC AIRLOCK player=Dev pos=79,63,-9 pressurized=true sheltered=false` (bascule), puis salle fermée
  `POC ENV_HUD ... sheltered=true` ; la preuve combinée `pressurized=true sheltered=true` reste celle de §10.
- HUD : `POC ENV_HUD ... temp_c=460 pressure_milli=1290 ...` et
  `POC OXYGEN_HUD ... text=Oxygène [░░░░░░░░░░] 0% ...` (danger), et sur Luna `POC ENV_HUD ... radiation_milli=29 sheltered=false`.
- Note : 3 morts du joueur pendant l'essai (oxygène/radiation/chute en survie) ; respawn puis créatif pour isoler
  les mesures. Serveur dédié arrêté après l'essai.

### 12.3 Recette `antirad_shot` en établi — PROUVÉE en jeu

- Établi réel placé et ouvert : `container.open` → `type=minecraft:crafting`, `containerId=2`, taille 10.
- Grille remplie depuis l'inventaire (recette shapeless) : `slot1=minecraft:glowstone_dust`,
  `slot2=minecraft:ice`, `slot3=minecraft:glass_bottle` → `slot0=space_cubism:antirad_shot` (count 1).
- Résultat pris en inventaire (`container.click mode=quick_move`) : `hotbar[8] = space_cubism:antirad_shot`
  (« Anti-Radiation Shot »).
- Capture : [antirad-crafting-table.png](antirad-crafting-table.png).

### 12.4 J5-3

- Non commencé : laissé pour le tour suivant (sas avec porte et cycle automatique, équilibrage final).

## 13. Suite J5b — glissade sur navire, sas automatique, équilibrage

Logs : `test/cubism-sable-2641/j5b-server.log`, `j5b-client.log`. Serveur dédié port 26017, un client `Dev`.

### 13.1 Glissade du joueur sur navire en rotation — NON RÉSOLUE

- Tentatives : gravité alignée sur le pont + friction, puis verrou de position dans le repère du sub-level
  (`POC GRAVITY_LOCK`). Le joueur reste détecté 1 à 5 s (`POC GRAVITY_TRACK ... tracking=true`, `up` suit),
  puis `tracking` repasse à `false` et le joueur quitte le pont (ex. `pos=(3501.5, 102.13, 3505.5)` →
  `(3501.5, 101.52, 3499.75)`). La cause exacte reste à trouver côté synchro Sable/Cubism.
- Correctif annexe livré : en créatif, l'oxygène et l'environnement ne blessent plus le joueur (isolation des essais).
- Le verrou de pont est conservé dans `PlayerGravity` (actif seulement quand `getTrackingSubLevel` est non vide).
- Capture d'essai : [sable-gravity-stay-attempt.png](sable-gravity-stay-attempt.png).

### 13.2 Sas avec porte et cycle automatique — PROUVÉ dans les deux sens

- Nouveau bloc `space_cubism:airlock_door` (fermé = collision pleine, ouvert = sans collision, fermeture auto 4 s).
- Contrôleur à 3 états visibles : fer = dépressurisé, or = cycle en cours (`cycling=true`), lapis = pressurisé.
- Cycle court 3 s (`CYCLE_TICKS=60`) ; pendant le cycle, les portes à 8 blocs sont fermées et verrouillées.
- Preuves :
  - `POC AIRLOCK phase=PRESSURIZING ... doors=1 pressurized=false cycling=true` (capture `sas-cycling-pressurize.png`),
  - `POC AIRLOCK phase=PRESSURIZED ... doors=1 pressurized=true cycling=false`, HUD `(sas pressurisé)`
    (capture `sas-pressurized.png`),
  - `POC AIRLOCK phase=DEPRESSURIZING ... doors=1 pressurized=true cycling=true` : pièce encore protégée, porte
    fermée et verrouillée (capture `sas-cycling-depressurize.png`),
  - `POC AIRLOCK phase=DEPRESSURIZED ... doors=1 pressurized=false cycling=false door_open=true`
    (capture `sas-depressurized-door-open.png`),
  - `POC AIRLOCK_DOOR pos=76, 70, -19 open=false auto_close=true` : fermeture automatique après 4 s
    (capture `sas-door-autoclosed.png`).
- Limite : la coupure est assurée par la collision pleine de la porte fermée ; aucun test de marche forcée contre
  la porte pendant le cycle n'a été fait (pas d'outil de déplacement clavier).

### 13.3 Équilibrage final — chiffres retenus

- Oxygène : `MAX_AIR=200`, drain `20/s` (10 s avant dégâts), dégâts `4` toutes les 2 s (10 s pour tuer à 20 PV).
  Mars basse pression sans combinaison : drain ×2 = `40/s` (5 s). Réserve `1500` unités à `5/s` = **300 s (5 min)**.
  Mesure survie : `charge 1460 → 1330` en 26 s = 5/s (durée totale 300 s). Recharge générateur = 1 Glace.
- Radiation : `+2 mSv/s` en zone radioactive (50 s pour atteindre 100 mSv), seuil critique `100 mSv`,
  dégâts `2` toutes les 2 s au-delà (10 s pour tuer à 20 PV), décroissance `1 mSv/s` hors zone radioactive,
  `antirad_shot` retire `50 mSv` (1 Glowstone + 1 Glace + 1 Flacon).
- Froid Luna (−130 °C) : seuil −40 °C, 3 s d'exposition, puis `2` dégâts toutes les 2 s (1 dps, 20 s pour tuer).
- Chaleur Vénus (460 °C) : seuil 100 °C, fatigue (Lenteur II) à 3 s, dégâts `4` toutes les 2 s après 6 s (2 dps).
- Pression Vénus (1,29 atm) : seuil 1,05 atm, dégâts ramenés de `6` (toutes les 1 s) à `4` toutes les 2 s
  (2 dps, 10 s pour tuer, aligné sur chaleur/oxygène).
- Pourquoi c'est jouable : chaque danger laisse ~10 s (ou 5 min de réserve) pour réagir avec le bon équipement,
  les dégâts tuent en 10 à 20 s sans protection, et chaque protection annule totalement le danger associé.
- Encore provisoire : le drain d'air ×2 sur Mars (5 s de grâce) et les nouveaux dégâts de pression Vénus (4/2 s)
  n'ont pas été validés par une mesure de mort chronométrée en survie (le joueur est mort pendant l'essai de
  durée de réserve, probablement d'une chute après téléportation).
- Correctif : en créatif, aucun dégât d'environnement (oxygène, froid, chaleur, pression, radiation).

## 14. Glissade sur navire en rotation — cause trouvée et corrigée ; validations survie

Logs : `test/cubism-sable-2641/j5c-slide-before.log`, `j5c-slide-before-client.log`, `j5c-mars-clean.log`,
`j5c-venus-clean.log`, `j5c-client.log`.

### 14.1 Instrumentation par tick

- `POC SLIDE_SRV` : tick, position, vitesse, `onGround`, `ship_pos`, `ship_up`, coordonnée locale du joueur dans le
  repère du sub-level, position théorique du point d'ancrage et écart `err` (blocs).
- `POC SLIDE_AS` : même mesure pour chaque armor stand à moins de 8 blocs du navire.
- `POC SLIDE_CLIENT` : position, vitesse, `onGround`, `tracking` côté client, chaque tick.

### 14.2 Mesures avant correction

- 2 °/s pendant 26 s : joueur `tracking=true`, `onGround=true`, `up=(0.000, 0.999, 0.038)` → `(0.000, 0.850, 0.527)` ;
  `err` monte par paliers de 0,04 à 0,50 puis 1,33 (paquets de position à 1 Hz), mais le joueur reste sur le pont.
- 10 °/s : le joueur reste sur le pont jusqu'à `up=(0.000, 0.979, 0.205)`, `err=0.753` ; au tick suivant
  `tracking=false` et le joueur tombe (`pos=(4511.500, 102.463, 4511.771)`). Côté client, à 01:42:28, il est à
  `z=4513.272` alors que le serveur le voit à `z=4514.871` : décalage d'environ 1,6 bloc.
- Armor stand sur le même navire : `tracking=true` en continu, `err=0.004` → `0.052` sur la même période ; il ne
  tombe pas avant le joueur. Ce n'est donc pas Sable qui lâche les entités du navire.

### 14.3 Cause exacte (côté Space Cubism)

- `EntitySubLevelUtilMixin.spacecubism$orientation` / `spacecubism$hasOrientation` renvoyaient une orientation
  personnalisée (le `up` lissé de `PlayerGravity`) pour tout joueur, y compris quand Sable le suit déjà sur un
  sub-level.
- Or Sable lit ce crochet dans `dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision`
  (`EntitySubLevelUtil.getCustomEntityOrientation(entity, partial)` aux offsets 228 et 825 de la méthode) pour
  orienter la boîte de collision et la direction « up » de l'entité.
- Le joueur recevait donc le repère lissé de Space Cubism, en retard sur la coque, au lieu du repère exact du navire.
  L'armor stand, sans orientation personnalisée, recevait le repère Sable et restait sur le pont.
- Aucun correctif n'est nécessaire dans Sable ni dans Cubism.

### 14.4 Correctif Space Cubism

- `PlayerGravity.orientation` et `PlayerGravity.hasOrientation` renvoient maintenant `null` / `false` quand
  `Sable.HELPER.getTrackingSubLevel(entity)` est non nul et non supprimé. Sable porte et oriente alors le joueur
  avec le repère du navire comme les autres entités. Le lissage reste actif uniquement hors sub-level Sable
  (gravité Cubism).

### 14.5 Mesures après correction (même instrumentation)

- 2 °/s pendant 26 s : joueur `tracking=true`, `onGround=true` tout du long ; `err=0.011` → `0.165` ;
  `up` jusqu'à `(0.000, 0.850, 0.527)` ; armor stand `err=0.084` → `0.137`. Le joueur reste sur le navire.
- 10 °/s : joueur `tracking=true`, `onGround=true`, `err` de `0.022` à `0.238` jusqu'à `up=(0.000, 0.721, 0.693)`.
  Au tick 1201, le joueur ET l'armor stand quittent le pont au même tick (`tracking=false` pour les deux,
  `err=8.725` pour l'armor stand). À ce stade le pont est incliné d'environ 44° : c'est la physique normale
  (la gravité fait glisser les deux entités), pas une désynchronisation du joueur.

### 14.6 Validation survie — Mars, drain d'air ×2

- Plateforme en pierre à `(0, 130, 0.5)` dans `space_cubism:mars`, téléportation sur la plateforme, `thermal_insulation`
  seulement (pas de combinaison, pas de casque, pas de chute).
- `POC OXYGEN` : `air=160` à 01:50:56, `120`, `80`, `40`, `0` à 01:51:00, soit **5 s** pour vider 200 unités
  (40/s = 20/s ×2).
- Premier `POC OXYGEN_HURT damage=4.0` à 01:51:00 (`hp=20`), puis toutes les 2 s (01:51:02, 01:51:04).
  La basse pression ajoute `1` dégât toutes les 2 s après 4 s. Mort à 01:51:04 (`Dev suffocated in a wall`),
  soit 8 s après l'arrivée sur Mars. Aucune chute dans ce chrono.

### 14.7 Validation survie — Vénus, pression 4 dégâts / 2 s

- Plateforme en pierre à `(0, 130, 0.5)` dans `space_cubism:venus`, casque spatial + réserve d'oxygène +
  `heat_shield` + `rad_shield`, sans combinaison renforcée.
- `POC ENV` : `heat_protected=true`, `pressure_protected=false`, `heat_hazard=false`, `pressure_hazard=true`.
  Seuls des `POC ENV_PRESSURE_HURT damage=4.0` apparaissent : 01:52:02 (`hp=16`), 01:52:04 (`hp=11.5`),
  01:52:06 (`hp=5.33`), 01:52:08 (`hp=0.0`).
- Mort à 01:52:08 (`Dev died`), soit 6 s après la téléportation (premier coup immédiat, puis un coup toutes
  les 2 s). Aucune chute ni autre dégât dans ce chrono.
- Mars : les deux chiffres provisoires du §13.3 sont donc validés en survie.

## 15. J5-4 — chaîne de quêtes et contenu par planète

### 15.1 Chaîne livrée

`data/space_cubism/quest_chain.json` contient 7 quêtes séquentielles. Une seule quête est active. Elle passe
`READY` quand l'objectif est complet, puis `/spacecubism quest claim` donne la récompense et débloque la suivante.

1. `j5_luna_first_step` — atteindre `space_cubism:luna` → +10 XP.
2. `j5_luna_mine` — miner un bloc sur Luna (`PlayerBlockBreakEvents.AFTER`) → 2 cartouches d'oxygène.
3. `j5_luna_craft_tank` — fabriquer `space_cubism:oxygen_tank` → 1 isolation thermique.
4. `j5_mars_reach` — atteindre `space_cubism:mars` → 1 combinaison renforcée.
5. `j5_mars_return_base` — rentrer dans l'Overworld à moins de 512 blocs de (0,5 ; 0,5) → 1 bouclier thermique.
6. `j5_venus_reach` — atteindre `space_cubism:venus` → 1 bouclier anti-radiations.
7. `j5_venus_return_base` — rentrer à la base → +50 XP.

Commandes : `/spacecubism quest chain` (liste et état) et `/spacecubism quest claim`. Les quêtes périodiques
journalières et hebdomadaires ne changent pas. `/spacecubism quest progress <id> <n>` accepte aussi un id de chaîne
pour les tests admin.

### 15.2 Contenu par planète

- Nouvelle ressource : `space_cubism:oxygen_canister` (« Cartouche d'oxygène »). Recettes : 1 glace + 1 fiole
  → 2 cartouches ; 4 boules de neige + 1 fiole → 1 cartouche. Elle remplit la réserve au générateur, comme la glace
  (log `source=canister`).
- Recettes de survie ajoutées pour jouer chaque planète seule : réserve d'oxygène, casque spatial, combinaison
  renforcée, isolation thermique, bouclier thermique, bouclier anti-radiations, générateur d'oxygène, porte et
  contrôleur de sas. Les 11 recettes sont reconnues par le serveur (`recipe give` : 11 × « Unlocked 1 recipe(s) »).
- Aide : nouvelle machine `survival_gear` (9 recettes) et recettes `canister_from_ice` / `canister_refill` dans
  `oxygen_generator`. EMI enregistre 5 machines (`POC HELP_EMI registered=true machines=5`) et ouvre les catégories
  (`POC HELP_EMI_OPEN machine=survival_gear`, `machine=oxygen_generator`, capture `docs/emi-survival-gear.png`).

### 15.3 Validation en jeu (02:13–02:17, serveur 26017, Dev)

- Serveur : `POC QUEST_LOADED quests=18 chain=7`.
- `j5_luna_first_step` : `POC QUEST_CHAIN_PROGRESS … progress=1/1`, `READY`, `CLAIMED … next=j5_luna_mine`
  (session précédente, état conservé après redémarrage).
- `j5_luna_mine` : passée `READY 1/1` par un vrai cassage de bloc sur Luna (`quest chain` l'affiche déjà `READY`
  avant la commande de test).
- `j5_luna_craft_tank` : créditée avec `/spacecubism quest progress j5_luna_craft_tank 1` (la détection en jeu
  vérifie la présence de la réserve dans l'inventaire toutes les 10 ticks ; le craft manuel en établi n'a pas été
  refait dans cette session, la recette est chargée et déblocable via `recipe give`).
- `j5_mars_reach`, `j5_mars_return_base`, `j5_venus_reach`, `j5_venus_return_base` : validées par les vrais
  déplacements (`/spacecubism tp mars|venus|overworld`), `READY` puis `CLAIMED` dans l'ordre.
- Fin : `POC QUEST_CHAIN_CLAIMED … quest=j5_venus_return_base reward="+50 XP" next=none`,
  `POC QUEST_CHAIN_DONE player=Dev`, liste finale : les 7 quêtes `CLAIMED 1/1`.
- Correctif : `/spacecubism help <machine>` envoie maintenant toujours la demande au client ; EMI est client-only
  et c'est le client qui vérifie sa présence. Avant, le serveur ne voyait pas EMI et n'ouvrait rien.
- Journaux : `test/cubism-sable-2641/j5d-chain.log`, `j5d-final.log`, `j5d-final-client.log`.

### 15.4 Ce qui reste ouvert pour Killian

- **Contenu à trancher** : les récompenses de la chaîne donnent du matériel déjà utile sur la planète suivante
  (isolation → Mars, combinaison → Vénus, etc.). À valider : faut-il aussi des plans, des blocs décoratifs ou des
  échantillons par planète ? La carte de Luna, Mars et Vénus n'a pas de biome ni de structure dédiée.
- **Équilibrage** : 7 quêtes suffisent pour un premier parcours ; les coûts des recettes de survie (fer, verre,
  cuivre) sont à ajuster selon la difficulté voulue. La cartouche d'oxygène (2 pour 1 glace + 1 fiole) est plus
  généreuse que la glace seule : à surveiller. Le rayon de 512 blocs pour la base est arbitraire.
- **Tests à compléter** : refaire le craft manuel de la réserve en établi et le remplissage avec une cartouche
  au générateur en survie (branche `source=canister`). Tester la chaîne à plusieurs joueurs et vérifier que la
  progression périodique journalière/hebdomadaire reste indépendante.
- **Idées de planètes suivantes** : Mercure (chaleur extrême, pas d'atmosphère, cycle jour/nuit long), une lune
  glacée de Jupiter ou Saturne (froid et glace comme ressource), Titan (atmosphère dense, méthane, pression à
  gérer), ou un astéroïde sans gravité (mine de fer/glace, retour obligatoire à la base).

## 16. J5-4 — fermeture des trois tests ouverts

Tests du 24/12 entre 02:20 et 02:29, serveur 26017, deux clients (Dev et Bob), XMX 4G, sans correctif.

### 16.1 Craft manuel de la réserve d'oxygène

- Dev en survie dans l'Overworld, établi posé à côté de lui, ouvert par clic droit.
- Ingrédients donnés puis placés à la main dans la grille 3×3 par clics : 4 lingots de fer, 1 fiole, 1 cartouche d'oxygène.
- La case résultat affiche `space_cubism:oxygen_tank` (slot 0, count 1). Transfert dans l'inventaire par `quick_move`, puis fermeture.
- `/clear Dev space_cubism:oxygen_tank 0` : « Found 1 matching item(s) on player Dev ».
- Captures : `docs/j5e-craft.png` (grille + résultat), `docs/j5e-craft-inventory.png` (objet dans l'inventaire).

### 16.2 Remplissage par cartouche au générateur (`source=canister`)

- Dev avec une réserve endommagée (`minecraft:damage=1000`, charge 500/1500) et 1 cartouche. Générateur placé devant lui.
- Clic droit sur le générateur : `POC OXYGEN_REFILL player=Dev charge=1500 max=1500 ice_consumed=false source=canister`.
- Ligne suivante : `POC OXYGEN player=Dev … tank=true charge=1500/1500`.
- Comptage après remplissage : `/clear Dev space_cubism:oxygen_canister 0` → « No items were found on player Dev ».
- Capture : `docs/j5e-refill.png` (HUD réserve 100 %).

### 16.3 Chaîne de quêtes à deux joueurs

- Fichiers de quêtes remis à zéro pour les deux joueurs ; Dev et Bob connectés en même temps.
- Départ : Bob est dans Luna, sa quête 1 passe `READY 1/1`. Dev est dans l'Overworld, sa quête 1 reste `ACTIVE 0/1`.
- 02:27:11 : `quest claim` de Dev échoue (« Quête active : Premier pas sur la Lune … 0/1 »). Bob réclame la quête 1 : `POC QUEST_CHAIN_CLAIMED player=Bob quest=j5_luna_first_step reward="+10 XP" next=j5_luna_mine`. Le second claim de Bob échoue sur `j5_luna_mine` (0/1). Un seul `CLAIMED` dans le journal.
- Dev atteint Luna : `POC QUEST_CHAIN_PROGRESS player=Dev quest=j5_luna_first_step` et `READY`. La liste de Bob ne change pas.
- Dev réclame la quête 1. À 02:27:43, les deux listes sont identiques : `j5_luna_first_step[CLAIMED 1/1] j5_luna_mine[ACTIVE 0/1]` ; le second claim de Dev échoue sur `j5_luna_mine` (0/1).
- Bob casse un vrai bloc sur Luna : `POC QUEST_CHAIN_PROGRESS player=Bob quest=j5_luna_mine objective=mine_block progress=1/1`, `READY`. Dev reste `j5_luna_mine[ACTIVE 0/1]` ; son claim échoue.
- Bob réclame `j5_luna_mine` : `POC QUEST_CHAIN_CLAIMED … reward="2 Oxygen Canister" next=j5_luna_craft_tank`. `/clear Bob space_cubism:oxygen_canister 0` → « Found 2 matching item(s) » (récompense une seule fois). Le second claim de Bob échoue sur `j5_luna_craft_tank` (0/1). Dev reste `j5_luna_mine[ACTIVE 0/1]`.
- Conclusion : progression séparée par joueur, aucune validation partagée, aucun déblocage ni récompense en double. Journaux : `test/cubism-sable-2641/j5e-tests.log`, `j5e-dev-client.log`, `j5e-bob-client.log`.
- Aucun correctif nécessaire : le jar et le SHA-256 ne changent pas.
