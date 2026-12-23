# J2 — test en jeu (23 décembre 2026)

Instance : `test/cubism-sable-2641` (XMX 4G, `CUBISM_XMX=4G`), monde neuf **Space Cubism**
`spacej2run<epoch>` créé via l'interface (le preset `space_cubism:solar` est expérimental).
Mods : Cubism 0.5.0, Sable 2.0.6-port.1, Fabric API 0.170.0, Space Cubism 0.1.0.
Un seul client de test lancé par ce chat ; aucun autre mod modifié.
Log complet de la réussite : `test/cubism-sable-2641/j2-success.log`.
Conduite du test : `gamemode spectator @a`, `/spacecubism tp overworld`, `/spacecubism vessel`,
`/spacecubism warp 300`, `/spacecubism launch luna`, attente de `POC LANDED ... luna result=PASS`,
`/spacecubism warp 500`, `/spacecubism launch mars`, attente de `POC LANDED ... mars result=PASS`.

## 1. Transfert réel du sub-level Sable (blocs + NBT + UUID)

Le vaisseau (3×3 blocs de fer + thruster, masse 37) est sérialisé par `SubLevelSerializer.toData`
(blocs, BlockEntities, NBT, pose, vitesse), retiré du niveau source, écrit dans
`space_cubism_transit/<uuid>.nbt` (858–863 octets), puis rechargé par `SubLevelSerializer.fullyLoad`
dans `space_cubism:space` avec **le même UUID** et son NBT (carburant 798 puis 637 conservé).
Un force-load ticket `COMMAND_FORCED` garde le vaisseau chargé en espace.

```
[19:51:17] [Server thread/INFO]: POC ASSEMBLED dim=minecraft:overworld uuid=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d blocks=10 thruster=0, 128, 5 be=true fuel=1000.0 mass=37.0 pos=(0.5, 127.52702702702703, 5.49999999627471)
[19:51:27] [Server thread/INFO]: POC LEFT_GRAVITY dim=minecraft:overworld y=669.25 exosphere_y=667.09 vy=92.82 gravity_share=1.00 ticks=202 fuel=798.00
[19:51:27] [Server thread/INFO]: POC TRANSIT_SAVED file=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d.nbt bytes=858
[19:51:27] [Server thread/INFO]: POC TRANSFER_REAL from=minecraft:overworld to=space_cubism:space uuid=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d same_uuid=true mass=37.0 fuel_before=798.00 fuel_after=798.00 active_before_transfer=true
[19:51:36] [Server thread/INFO]: POC TRANSIT_FILE_DELETED file=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d.nbt deleted=true
[19:51:36] [Server thread/INFO]: POC TRANSFER_REAL from=space_cubism:space to=space_cubism:luna uuid=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d same_uuid=true mass=37.0 fuel_before=798.00 fuel_after=798.00 pos=(0.50, 150.50, 0.50)
[19:51:56] [Server thread/INFO]: POC LEFT_GRAVITY dim=space_cubism:luna y=670.08 exosphere_y=667.09 vy=151.50 gravity_share=0.98 ticks=161 fuel=637.00
[19:51:56] [Server thread/INFO]: POC TRANSIT_SAVED file=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d.nbt bytes=863
[19:51:56] [Server thread/INFO]: POC TRANSFER_REAL from=space_cubism:luna to=space_cubism:space uuid=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d same_uuid=true mass=37.0 fuel_before=637.00 fuel_after=637.00 active_before_transfer=true
[19:52:11] [Server thread/INFO]: POC TRANSIT_FILE_DELETED file=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d.nbt deleted=true
[19:52:11] [Server thread/INFO]: POC TRANSFER_REAL from=space_cubism:space to=space_cubism:mars uuid=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d same_uuid=true mass=37.0 fuel_before=637.00 fuel_after=637.00 pos=(0.50, 150.50, 0.50)
```

## 2. Thruster piloté par son BlockEntity, carburant consommé

`ThrusterBlockEntity` implémente `BlockEntitySubLevelActor` : à chaque tick physique, il consomme
20 unités/s de carburant et applique `masse × 25 m/s²` le long de son +Y local via
`QueuedForceGroup` `ForceGroups.PROPULSION`, avec réveil du corps rigide. Aucun contrôleur externe
n'applique la poussée. Carburant : 1000 au départ → 798 après la sortie d'Overworld (202 ticks),
puis 798 → 637 après la sortie de Luna (161 ticks).

```
[19:51:17] [Server thread/INFO]: POC LAUNCH uuid=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d from=minecraft:overworld target=space_cubism:luna pos=( 5.000E-1  1.269E+2  5.500E+0) fuel=1000.0 active=true accel=true
[19:51:18] [Server thread/INFO]: POC ASCEND tick=10 y=128.73 vy=6.84 mass=37.0 gravity_share=1.00 exosphere_y=667.09 thruster_active=true fuel=990.00
[19:51:18] [Server thread/INFO]: POC ASCEND tick=20 y=133.96 vy=13.37 mass=37.0 gravity_share=1.00 exosphere_y=667.09 thruster_active=true fuel=980.00
[19:51:19] [Server thread/INFO]: POC ASCEND tick=30 y=142.38 vy=19.62 mass=37.0 gravity_share=1.00 exosphere_y=667.09 thruster_active=true fuel=970.00
[19:51:19] [Server thread/INFO]: POC ASCEND tick=40 y=153.86 vy=25.60 mass=37.0 gravity_share=1.00 exosphere_y=667.09 thruster_active=true fuel=960.00
[19:51:20] [Server thread/INFO]: POC ASCEND tick=50 y=168.27 vy=31.31 mass=37.0 gravity_share=1.00 exosphere_y=667.09 thruster_active=true fuel=950.00
[19:51:20] [Server thread/INFO]: POC ASCEND tick=60 y=185.47 vy=36.77 mass=37.0 gravity_share=1.00 exosphere_y=667.09 thruster_active=true fuel=940.00
[19:51:21] [Server thread/INFO]: POC ASCEND tick=70 y=205.35 vy=41.99 mass=37.0 gravity_share=1.00 exosphere_y=667.09 thruster_active=true fuel=930.00
```

## 3. Trajet réel dans space_cubism:space, arrivée et rentrée

Traversée Overworld → espace → Luna (50 000 blocs logiques) puis Luna → espace → Mars
(150 000 blocs), avec accélération du temps `/spacecubism warp 300` puis `500` :
vitesse 20 blocs/s, distance et ETA calculées, fichier de transit supprimé à l'arrivée.

```
[19:51:27] [Server thread/INFO]: POC THRUSTER_OFF_IN_SPACE fuel=798.00 active=false distance=50000.0 vmax=20.0 accel=true eta=2502.00s warp=300.00x eta_real=8.34s
[19:51:28] [Server thread/INFO]: POC TRANSIT x=5747.93 progress=5747.43/50000.00 speed=20.00 elapsed_real=1.00s eta_real=8.34s
[19:51:29] [Server thread/INFO]: POC TRANSIT x=11747.93 progress=11747.43/50000.00 speed=20.00 elapsed_real=2.00s eta_real=8.34s
[19:51:30] [Server thread/INFO]: POC TRANSIT x=17747.93 progress=17747.43/50000.00 speed=20.00 elapsed_real=3.00s eta_real=8.34s
[19:51:31] [Server thread/INFO]: POC TRANSIT x=23747.93 progress=23747.43/50000.00 speed=20.00 elapsed_real=4.00s eta_real=8.34s
[19:51:32] [Server thread/INFO]: POC TRANSIT x=29747.93 progress=29747.43/50000.00 speed=20.00 elapsed_real=5.00s eta_real=8.34s
[19:51:33] [Server thread/INFO]: POC TRANSIT x=35747.93 progress=35747.43/50000.00 speed=20.00 elapsed_real=6.00s eta_real=8.34s
[19:51:34] [Server thread/INFO]: POC TRANSIT x=41747.93 progress=41747.43/50000.00 speed=20.00 elapsed_real=7.00s eta_real=8.34s
```

Note mémoire : le déplacement physique du sub-level en espace est fait une fois par seconde (et à
l'arrivée). La version précédente qui téléportait le sub-level à chaque tick chargeait des milliers
de chunks vides et a provoqué un `OutOfMemoryError: Java heap space` pendant la sauvegarde des
chunks ; avec ce rythme, Luna puis Mars sont arrivés sans OOM.

## 4. Gravité Cubism réelle, affaiblie selon la distance

`dimension_physics/{luna,mars,venus}.json` met `base_gravity` à `[0,0,0]`. `PlanetGravity` applique
à chaque tick physique, au centre de masse et via `ForceGroups.GRAVITY`, la direction de
`CubeGravity.spacePull` × `share` (1 au sol, décroît jusqu'à l'exosphère) × gravité de surface :
Luna 4,2 m/s², Mars 6,3 m/s², Vénus 8,9 m/s². Aucune modification de Cubism n'a été nécessaire.

```
[19:51:36] [Server thread/INFO]: POC DESCEND tick=10 y=150.00 vy=-1.99 speed=1.99 rest=0.00 gravity_share=1.00 g=4.20
[19:51:37] [Server thread/INFO]: POC DESCEND tick=20 y=148.46 vy=-4.07 speed=4.07 rest=0.00 gravity_share=1.00 g=4.20
[19:51:37] [Server thread/INFO]: POC DESCEND tick=30 y=145.88 vy=-6.15 speed=6.15 rest=0.00 gravity_share=1.00 g=4.20
[19:51:38] [Server thread/INFO]: POC DESCEND tick=40 y=142.26 vy=-8.21 speed=8.21 rest=0.00 gravity_share=1.00 g=4.20
[19:51:38] [Server thread/INFO]: POC DESCEND tick=50 y=137.61 vy=-10.27 speed=10.27 rest=0.00 gravity_share=1.00 g=4.20
[19:51:39] [Server thread/INFO]: POC DESCEND tick=60 y=131.94 vy=-12.31 speed=12.31 rest=0.00 gravity_share=1.00 g=4.20
[19:51:39] [Server thread/INFO]: POC DESCEND tick=70 y=125.25 vy=-14.34 speed=14.34 rest=0.00 gravity_share=1.00 g=4.20
[19:51:40] [Server thread/INFO]: POC DESCEND tick=80 y=117.54 vy=-16.37 speed=16.37 rest=0.00 gravity_share=1.00 g=4.20
[19:51:40] [Server thread/INFO]: POC DESCEND tick=90 y=108.83 vy=-18.38 speed=18.38 rest=0.00 gravity_share=1.00 g=4.20
[19:51:41] [Server thread/INFO]: POC DESCEND tick=100 y=99.11 vy=-20.38 speed=20.38 rest=0.00 gravity_share=1.00 g=4.20
[19:51:41] [Server thread/INFO]: POC DESCEND tick=110 y=88.40 vy=-22.37 speed=22.37 rest=0.00 gravity_share=1.00 g=4.20
[19:51:42] [Server thread/INFO]: POC DESCEND tick=120 y=76.69 vy=-24.36 speed=24.36 rest=0.00 gravity_share=1.00 g=4.20
```

## 5. Planètes : Luna puis Mars (atterrissage PASS)

```
[19:51:45] [Server thread/INFO]: POC LANDED dim=space_cubism:luna uuid=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d same_uuid=true y=47.53 vy=0.02 speed=0.02 mass=37.0 fuel=798.00 ticks=175 result=PASS
[19:52:18] [Server thread/INFO]: POC LANDED dim=space_cubism:mars uuid=31d0d011-00db-4cfb-a26f-5a07d5ef3e9d same_uuid=true y=47.53 vy=0.04 speed=0.04 mass=37.0 fuel=637.00 ticks=145 result=PASS
```

- Luna : `POC LANDED dim=space_cubism:luna ... y=47.53 vy=0.02 speed=0.02 mass=37.0 fuel=798.00 result=PASS`
- Mars : `POC LANDED dim=space_cubism:mars ... y=47.53 vy=0.04 speed=0.04 mass=37.0 fuel=637.00 result=PASS`
- Gravité observée sur Mars : `g=6.30` ; sur Luna : `g=4.20`.

## Limites connues (dette J3/J4)

- Lancement à plat : le vaisseau est remis d'aplomb et à l'arrêt au décollage ; la poussée ne suit pas
  encore une orientation pilotée.
- Atterrissage sec : pas de rétro-fusée automatique ni de jambes ; le vaisseau tombe et se pose sous
  la gravité Cubism.
- Le joueur n'est pas embarqué dans le vaisseau pendant le transit : il est téléporté à l'entrée dans
  l'espace et à l'arrivée sur la planète.
- La gravité n'est pas encore ressentie par le joueur (HUD/effets au J4).
- Le ciel de l'espace n'a pas d'étoiles dédiées ni de planètes visibles dans le ciel.
- Le trajet J2 est scripté (vitesse/distance) ; le J3 le remplace par une simulation physique.
- Autres instances Minecraft d'autres chats sur la machine : le test attend qu'aucun `KnotClient`
  ne tourne avant de lancer le nôtre.
