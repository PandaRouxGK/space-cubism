# Space Cubism

Mod d'exploration spatiale pour Minecraft 26.4.1 Fabric, compatible avec Cubism 26.4.1 et Sable 26.4.1.

Le plan complet est dans [PLAN.md](PLAN.md).

## État

- J0 : dépôt et plan posés.
- J1 : squelette Fabric 26.4.1, dimensions `space_cubism:luna`, `mars`, `venus` (cubes Cubism) et
  `space_cubism:space` (vide). Preuve de concept en jeu : vaisseau Sable avec thruster qui décolle de
  l'Overworld, dépasse l'exosphère de Cubism, est transféré sur Luna et s'y pose. Voir
  [docs/J1-TEST.md](docs/J1-TEST.md).
- J2 : transfert réel du sub-level Sable entre dimensions (même UUID, blocs + NBT + carburant),
  thruster avec BlockEntity et carburant, trajet réel dans `space_cubism:space` (Luna puis Mars),
  gravité Cubism affaiblie par la distance sans modifier Cubism. Voir [docs/J2-TEST.md](docs/J2-TEST.md).
- J3 (fait) : système solaire réaliste avec orbites calculées dans le temps, attraction
  newtonienne des planètes dans l'espace, traînée selon la pression d'air de Sable, simulation de
  vol réelle (poussée + gravité + traînée, temps accéléré en option), conservation de la vitesse au
  transfert. Test en jeu Overworld → Luna : [docs/J3-TEST.md](docs/J3-TEST.md). Portail IPR : hook
  seulement, transfert réel en secours pour l'instant. Voir PLAN.md §2.7.
- J4 (en cours) : gravité joueur lissée et diffusée à tous les clients (`GravityFramePayload`), mesure d'orbite
  `/spacecubism orbit measure`, quêtes (`/spacecubism quest`), aide machines `/spacecubism help` + plugin EMI
  (4 machines, 8 recettes), atterrissages Mars et Vénus à 0,05 m/s, Luna freinée à 0,01 m/s, gravité vue par
  un second joueur en serveur dédié, première tranche survie air/oxygène (casque + réserve, dégâts et HUD).
  Réserve d'oxygène consommable (5 min en survie, pas de drain en créatif) + générateur d'oxygène, Mars air/oxygène,
  température/pression (froid Luna, chaleur et pression Vénus, basse pression Mars), radiation Luna/Mars avec compteur
  et protection `rad_shield` ; radiation persistante (NBT par joueur), abri par blocs, sas pressurisé
  (`airlock_controller`), décroissance de la dose hors zone radioactive, traitement `antirad_shot`.
  J5-1 : gravité sur navire Sable en rotation prouvée en jeu (couple réel `applyTorqueImpulse`, `tracking=true`,
  `up` suit la rotation serveur et client) ; non-régression courte rejouée ; recette `antirad_shot` testée en établi.
  J5b : sas avec porte `airlock_door` et cycle automatique 3 s (verrouillé pendant le cycle, fermeture auto 4 s),
  créatif sans dégâts d'environnement, pression Vénus rééquilibrée ; la glissade du joueur sur navire en rotation
  a été corrigée : orientation personnalisée Space Cubism retirée pour les joueurs suivis par Sable ; validée à 2 °/s
  (26 s sur le pont) et comparée à un armor stand ; drain d'air ×2 sur Mars et pression Vénus validés en survie.
  Voir [docs/J4-TEST.md](docs/J4-TEST.md) §12, §13 et §14.
  J5-4 : chaîne de 7 quêtes JSON de Luna à Vénus (atteindre, miner, fabriquer, rentrer à la base), cartouche
  d'oxygène et recettes de survie pour jouer chaque planète seule, aide EMI `survival_gear` et `oxygen_generator`.
  Voir [docs/J4-TEST.md](docs/J4-TEST.md) §15.
- J6 : générateur de terrain dédié à Luna (`space_cubism:luna`) : régolithe gris clair, cratères de quatre tailles avec
  rebord, éjectas et pic central, mers de basalte gris foncé, biome fixe `space_cubism:luna_surface` sans pluie, nuages,
  végétation ni eau. Palette vanilla uniquement (Space Cubism n'a pas de bloc regolith). Test en jeu et captures :
  [docs/J6-TEST.md](docs/J6-TEST.md).
- Licence : MIT (voir [LICENSE](LICENSE)).
