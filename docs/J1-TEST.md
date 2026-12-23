# J1 — test en jeu (23 décembre 2026)

Instance : `test/cubism-sable-2641` (port MCP 26003), monde `spacej2` créé avec le preset
**Space Cubism** (monde marqué expérimental à cause des dimensions ajoutées).
Mods : Cubism 0.5.0, Sable 2.0.6-port.1, Fabric API 0.170.0, Space Cubism 0.1.0.
Un seul client de test lancé par ce chat ; XMX 4G ; aucun autre mod modifié.

## Dimensions présentes

`world.getDimensions` : `minecraft:overworld`, `minecraft:the_nether`, `minecraft:the_end`,
`space_cubism:luna`, `space_cubism:mars`, `space_cubism:venus`, `space_cubism:space`.

## Preuve de concept (extrait de `logs/latest.log`)

```
POC ASSEMBLED dim=minecraft:overworld uuid=6cfa1305-... blocks=10 thruster=0, 84, 5 mass=37.0
POC LAUNCH uuid=6cfa1305-... pos=(0.5, 83.53, 5.5)
POC ASCEND tick=10  y=85.20   vy=6.15   mass=37.0 gravity_share=1.0 exosphere_y=667.09
POC ASCEND tick=100 y=234.96  vy=55.76  mass=37.0 gravity_share=1.0 exosphere_y=667.09
POC ASCEND tick=210 y=661.01  vy=94.58  mass=37.0 gravity_share=1.0 exosphere_y=667.09
POC LEFT_GRAVITY dim=minecraft:overworld y=670.57 exosphere_y=667.09 vy=95.12 ticks=212
POC ASSEMBLED dim=space_cubism:luna uuid=b631f6a3-... blocks=10 thruster=0, 141, 0 mass=37.0 pos=(0.5, 140.53, 0.5)
POC TRANSFER from=minecraft:overworld to=space_cubism:luna old_uuid=6cfa1305-... new_uuid=b631f6a3-... luna_gravity=-4.2
POC DESCEND tick=100 y=89.90 vy=-20.28
POC DESCEND tick=110 y=83.50 vy=-0.17  speed=1.20   (contact avec le terrain de Luna)
POC LANDED dim=space_cubism:luna uuid=b631f6a3-... y=83.25 vy=-9.4e-6 speed=4.0e-5 mass=37.0 ticks=153 result=PASS
```

- Le vaisseau est un sub-level Sable réel (10 blocs : plateforme 3×3 en fer + thruster au centre,
  masse 37, `SubLevelAssemblyHelper.assembleBlocks`).
- Le thruster pousse avec une accélération de 25 m/s² ; Sable applique la gravité -11 de l'Overworld.
- L'exosphère de Cubism est atteinte à y = 667,09 (`centerY + CubeGravity.exosphereRadius()`), le
  vaisseau la dépasse à y = 670,57 et déclenche le transfert.
- À l'arrivée, le vaisseau est reconstruit au-dessus de la face UP de Luna (ancre 0, 140, 0) et tombe
  sous la gravité Sable de Luna (-4,2 m/s², fichier `dimension_physics/luna.json`).
- Il se pose sur le terrain Cubism de Luna à y = 83,25, vitesse quasi nulle pendant 20 ticks : PASS.

Captures : `captures/space-j1-landed.png` (joueur sur le vaisseau posé sur le terrain de Luna),
`captures/space-j1-luna.png` (premier TP sur Luna).

## Limites connues du J1 (dette pour J2)

- Le transfert entre dimensions est la version simplifiée : le vaisseau est retiré de l'Overworld
  et le même modèle (3×3 fer + thruster) est reconstruit dans Luna. Aucun bloc, NBT, entité ou
  inventaire n'est transporté. Le désassemblage/réassemblage réel est à faire en J2.
- Le thruster est un bloc `space_cubism:thruster` mais la poussée est appliquée par `VesselPoc`
  (contrôleur serveur) sur le sub-level suivi, pas par un BlockEntity actor du bloc lui-même.
  Sans commande `/spacecubism launch`, le thruster ne fait rien.
- La poussée ne dépend pas encore du carburant ni de la pression ; la gravité de Sable dans
  l'Overworld reste constante (-11) : Cubism ne fait qu'affaiblir la sienne. Le `gravity_share`
  de Cubism est seulement journalisé (il vaut ~1 jusqu'à l'exosphère puis 0 au-delà).
- `space_cubism:space` existe (vide, gravité Sable 0) mais le trajet réel dans l'espace n'est
  pas encore branché ; le transfert est direct Overworld → Luna.
- Mars et Vénus existent en dimensions Cubism avec leur gravité Sable, sans preuve de concept.
- Téléporter un joueur avec `/tp` dans une dimension Cubism sans transition le fait parfois
  traverser le terrain côté client (chunks pas encore prêts). `/spacecubism tp` utilise
  `TeleportTransition` et se pose correctement.
- Le preset `space_cubism:solar` déclenche l'avertissement « expérimental » de Minecraft.
