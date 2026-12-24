# Test J6 — générateur de terrain dédié à Luna

Instance isolée `test/cubism-luna-2641` (port mcpfabric 26041, XMX 4G via `CUBISM_XMX`, Vulkan).
Monde neuf `luna-j6` créé par l'interface avec le preset `generator.space_cubism.solar`, mode créatif, commandes activées.
Log de preuve : `test/cubism-luna-2641/logs/latest.log`. Le dossier de test n'est pas versionné ici.

## 1. Génération

- Dimensions chargées : `minecraft:overworld`, `space_cubism:mars`, `space_cubism:venus`, `space_cubism:luna`,
  `minecraft:the_end`, `space_cubism:space`, `minecraft:the_nether`.
- `Cube world settings: {"diameter_chunks":24,"edge_rounding":2,"spawn_face":"up","pregen":"whole_cube","extra_item_sources":true}`.
- Pré-génération complète : `Generated 20184 chunk columns in 69 s`.
- `Applied 69 biome modifications to 69 of 69 new biomes`.
- Aucune exception de chunk, de feature ou de datapack dans le log (seules les erreurs habituelles EMI, Realms et
  `create:flywheel` apparaissent).
- Biome de la surface : `perception.scan` renvoie `space_cubism:luna_surface` sur tous les chunks de Luna.
- Blocs de surface observés sur 16 384 colonnes de la face supérieure : andésite 5 903, pierre 4 880, diorite 2 145,
  tuf 1 523, smooth_basalt 1 108, calcite 428, basalte 347, blackstone 50. Aucun bloc d'eau, de glace, de végétation
  ou de bois.
- Relief : hauteurs de surface entre y=51 et y=64 sur la face testée ; mer de basalte gris foncé (smooth_basalt,
  basalte, blackstone) plus basse de 8 à 12 blocs que les hautes terres, avec rebords de cratères dégagés.
- Space Cubism n'a pas de bloc « regolith » existant (seulement des machines et des objets) : la palette utilise
  donc les blocs vanilla gris clair (andésite, pierre, diorite, tuf, calcite) pour le régolithe et les éjectas, et
  les blocs de basalte pour les mers et les hautes terres sombres. Aucun bloc nouveau n'a été créé.

## 2. Captures avec F3 (dossier `docs/`)

- `luna-j6-sol-mer-crateres.png` : vue au sol depuis le bord sud de la mer (y=62, F3 visible), montrant la plaine de
  basalte gris foncé, les rebords de cratères et les hautes terres claires.
- `luna-j6-sol-cratere.png` : vue au sol dans un cratère d'impact (x=43, z=-43, F3 visible), avec le fond plus bas et
  le rebord surélevé.
- `luna-j6-vol-mer-crateres.png` : vue en vol au-dessus du cratère nord-ouest (y≈74, F3 visible), montrant la mer
  basaltique et plusieurs cratères et reliefs autour.
- `luna-j6-vol-cratere-mer.png` : autre vue en vol au-dessus du cratère nord-est, avec la mer en arrière-plan.

Le ciel est noir, sans nuage ni pluie, sur toutes les captures.

## 3. Gravité, pression, oxygène et radiation

- Téléportation : `POC TP player=Dev dim=space_cubism:luna y=130.0`.
- Pression et température : `POC ENV player=Dev dim=space_cubism:luna temp_c=-130 pressure_milli=0 ... cold_hazard=true heat_hazard=false pressure_hazard=false low_pressure_hazard=false`.
- Oxygène : `POC OXYGEN player=Dev dim=space_cubism:luna air=180 max=200 ... state=DRAIN`, puis `air=0 ... state=EMPTY`
  et messages de HUD « Oxygène épuisé ».
- Radiation : `POC ENV_RAD ... dim=space_cubism:luna dose_milli=100 limit_milli=100 radioactive=true ... hazard=true`.
- Gravité : `POC GRAVITY_CLIENT entity=3220 up=(0.000, 1.000, -0.001)` ; le vecteur suit la surface Cubism et la
  valeur Luna `4.2` de `PlanetGravity` et `solar_system.json` n'a pas été modifiée (dimension type
  `cubism:cube_overworld` inchangée).
- En créatif, les dégâts d'environnement sont coupés par le mod (les journaux d'environnement et d'oxygène restent
  actifs). Les effets de potion (`levitation`, `slow_falling`) sont fortement atténués sur Luna ; les captures en vol
  ont été prises avec `jump_boost` (saut à y≈74) pendant les tests.

## 4. Aller-retour Terre ↔ Luna

- Luna → Overworld : `spacecubism tp overworld`, log `POC TP player=Dev dim=minecraft:overworld y=130.0`
  (10:46:50), joueur revenu en survie sur l'Overworld, puis créatif rétabli.
- Overworld → Luna : `spacecubism tp luna`, log `POC TP player=Dev dim=space_cubism:luna y=130.0`
  (10:47:44), joueur reposé sur le relief lunaire, environnements et oxygène de Luna rétablis.
- Le transfert par vaisseau n'a pas été rejoué : il n'a pas été modifié par ce lot (tests J1 à J4).

## 5. Commits et jar

- `9448222` J6-1 : générateur de terrain dédié à Luna.
- `e49a004` J6-2 : helper de routeur Luna hors mixin (corrige le démarrage du client).
- Jar : `mods/space-cubism/build/libs/space-cubism-0.1.0.jar`,
  SHA-256 `6677c75ceb4e7150301b8e2390b3453942091ac35a4005facaa7efbc63f94a1a`.
