# J3 — système solaire réaliste et physique (test en jeu, 23 décembre 2026)

Instance `test/cubism-sable-2641` (XMX 4G), monde neuf Space Cubism, un seul client de test lancé par ce
chat. Log complet : `test/cubism-sable-2641/j3-success.log`.
Conduite : `/spacecubism orbit`, `/spacecubism warp 50`, `/spacecubism accel on`,
`/spacecubism launch luna` ; attente de `POC LANDED dim=space_cubism:luna ... result=PASS`.

## Ce qui est en place

- `SolarSystemData` lit `data/space_cubism/solar_system.json` : rayons orbitaux 50 000 / 150 000 /
  400 000 blocs, périodes 6 000 / 31 177 / 135 765 s (3ᵉ loi de Kepler), phases 0° / 90° / 180°,
  masses compressées 2,32e15 / 3,48e15 / 4,92e15 kg, gravité de surface 4,2 / 6,3 / 8,9 m/s².
  Position à l'instant t : `p(t) = (r cos(phase + 2π t/T), 0, r sin(phase + 2π t/T))`.
  Commande `/spacecubism orbit` et log `POC ORBIT` (angle, position, période, rayon, masse).
- `SpacePhysics` (branché sur `FabricSablePrePhysicsTickEvent`) :
  - dans `space_cubism:space` : attraction newtonienne de toutes les planètes
    `a = Σ G M_i (p_i - p) / max(|p_i - p|, 16)^3` appliquée à chaque sub-level Sable (vaisseau du
    joueur comme sub-level libre) via `ForceGroups.GRAVITY` ; `universal_drag = 0`, aucun frein
    artificiel ;
  - dans les dimensions planétaires : traînée `F = -½ ρ C_d A v |v|` avec
    `ρ = 1,225 × pression Sable` (`DimensionPhysicsData.getAirPressure`), `C_d = 0,8`, `A = 9 m²`,
    via `ForceGroups.DRAG`. Pression nulle au-dessus de `atmosphere_top` grâce aux courbes
    `pressure_function` de Mars (260 blocs) et Vénus (400 blocs) ; Luna `base_pressure = 0`.
- `VesselPoc` : plus de trajet scripté. La position et la vitesse du vaisseau sont simulées :
  `v += (poussée + gravité des planètes + traînée) dt`, `p += v dt`, guidage par vitesse cible
  (vitesse orbitale de la planète + vitesse de rapprochement qui s'annule au rayon de capture 500),
  sous-pas adaptatifs (≤ 20 blocs par pas), accélération du temps optionnelle
  (`/spacecubism accel on` + `/spacecubism warp N`, défaut temps réel). Poussée = 25 m/s² du thruster
  (carburant 5 000, 20/s). Synchronisation du sub-level Sable réel une fois par seconde.
- `POC GATE` : `PlanetGate.preferredPath()` détecte `immersive_portals` ; le lien de portail IPR
  effectif reste à faire, le transfert réel `ShipTransfer` est utilisé en secours (et journalisé).

## Preuves dans le log

```
[20:33:17] [Render thread/INFO]: POC SOLAR_SYSTEM_LOADED bodies=3 G=6.674E-11 softening=16.0
[20:35:31] [Server thread/INFO]: POC ORBIT space_cubism:luna: angle=0.8deg pos=(49995.6, 0.0, 659.7) T=6000s r=50000 M=2.32e+15kg
[20:35:31] [Server thread/INFO]: POC ORBIT space_cubism:mars: angle=90.1deg pos=(-380.9, 0.0, 149999.5) T=31177s r=150000 M=3.48e+15kg
[20:35:31] [Server thread/INFO]: POC ORBIT space_cubism:venus: angle=180.0deg pos=(-399999.9, 0.0, -233.3) T=135765s r=400000 M=4.92e+15kg
[20:35:41] [Server thread/INFO]: POC GATE from=minecraft:overworld to=space_cubism:space preferred=SHIP_TRANSFER_FALLBACK used=SHIP_TRANSFER_FALLBACK
[20:35:41] [Server thread/INFO]: POC TRANSFER_REAL from=minecraft:overworld to=space_cubism:space uuid=931cfd6c-2f14-4e07-98ce-791fe36c702a same_uuid=true mass=37.0 fuel_before=4798.00 fuel_after=4798.00 active_before_transfer=true velocity_before=(0.00, 92.82, -0.00) velocity_after=(92.80, 0.00, 2.20)
[20:35:42] [Server thread/INFO]: POC FLIGHT pos=(4640.49, 100.50, 110.55) vel=(92.80, -0.00, 2.20) speed=92.83 target_dist=45365.29 thrust=0.00 gravity=0.00 fuel=4798.00 elapsed_real=1.00s warp=50.00x
[20:35:43] [Server thread/INFO]: POC FLIGHT pos=(37035.38, 29.92, 4843.07) vel=(769.21, -1.85, 148.43) speed=783.40 target_dist=12649.52 thrust=25.00 gravity=0.00 fuel=3779.00 elapsed_real=2.00s warp=50.00x
[20:35:43] [Server thread/INFO]: POC FLIGHT pos=(48879.28, 1.18, 7831.23) vel=(58.61, -0.16, 60.02) speed=83.89 target_dist=497.66 thrust=25.00 gravity=0.59 fuel=3192.57 elapsed_real=2.60s warp=50.00x
[20:35:43] [Server thread/INFO]: POC VELOCITY_CONSERVED dim=space_cubism:luna before=67.39 mapped=67.39 same_magnitude=true
[20:35:44] [Server thread/INFO]: POC DESCEND tick=10 y=116.39 vy=-69.05 speed=69.05 rest=0.00 gravity_share=1.00 g=4.20 pressure=0.00
[20:35:44] [Server thread/INFO]: POC DESCEND tick=20 y=81.40 vy=-70.80 speed=70.80 rest=0.00 gravity_share=1.00 g=4.20 pressure=0.00
[20:35:45] [Server thread/INFO]: POC DESCEND tick=30 y=64.52 vy=0.00 speed=0.00 rest=3.00 gravity_share=1.00 g=4.20 pressure=0.00
[20:35:45] [Server thread/INFO]: POC DESCEND tick=40 y=64.52 vy=0.00 speed=0.00 rest=13.00 gravity_share=1.00 g=4.20 pressure=0.00
[20:35:46] [Server thread/INFO]: POC LANDED dim=space_cubism:luna uuid=931cfd6c-2f14-4e07-98ce-791fe36c702a same_uuid=true y=64.52 vy=0.00 speed=0.00 mass=37.0 fuel=3192.57 ticks=47 result=PASS
```

- Vitesse conservée dans le vide : 1ʳᵉ seconde en espace, poussée 0, vitesse constante 92,83 m/s
  (aucune friction) ; puis poussée 25 m/s² (carburant 4798 → 3779 → 3192,57).
- Gravité newtonienne visible à l'approche de Luna (`gravity=0.59 m/s²` à ~500 blocs du centre).
- Capture à `target_dist=497.66`, vitesse relative 67,39 m/s conservée à la magnitude près
  (`same_speed=true`, `same_magnitude=true`).
- Atterrissage Luna : `POC LANDED ... g=4.20 ... pressure=0.00 ... result=PASS`.

## Dette et limites restantes

- Portail IPR : hook de sélection seulement ; le portail réel (face UP ↔ position orbitale) reste à
  implémenter et à tester dans une instance avec IPR. Le transfert de secours est utilisé quand IPR
  est absent.
- Atterrissage sec avec vitesse résiduelle (ici 67 m/s) : le vaisseau est arrêté par le terrain ; il
  faudra un freinage final ou des jambes.
- Lancement à plat, joueur non embarqué pendant le transit (téléporté à l'entrée et à l'arrivée),
  gravité joueur non branchée, ciel de l'espace sans étoiles/planètes dédiées.
- Pas d'attraction du soleil, orbites circulaires coplanaires, masses compressées.
- Un seul vol de test (Overworld → Luna) ; Mars et Vénus n'ont pas été rejoués avec la nouvelle
  simulation.
- Autres instances Minecraft d'autres chats : attente d'aucun `KnotClient` avant de lancer le nôtre.
