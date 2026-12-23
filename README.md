# CraftWarPractice 1.0.0
Plugin de Practice PvP para Paper 1.21.4+ (Java 21). Los bots necesitan el plugin Citizens en el servidor.
Se compila con GitHub Actions (workflow .github/workflows/build.yml). El .jar aparece en Actions > Artifacts.
Comandos: /practice help

## Bots (v1.1)
Los bots usan la entidad Mannequin de Paper (1.21.9+): modelo de jugador con skin, vida y knockback reales, sin Citizens.
En servidores anteriores se usa Citizens si esta instalado y, si no, un cuerpo de mob (Husk) que funciona en cualquier version. Opcion `bots.provider` en config.yml (auto | mannequin | citizens).
Compilar requiere la API de Paper 1.21.10 (ya configurada en build.gradle.kts).

## Novedades v1.2
- Bots con skins de los personajes de Minecraft (Steve, Alex, Ari, Efe, Kai, Makena, Noor, Sunny, Zuri) o de una cuenta real (bots.yml).
- Los bots usan lo que tengan en su kit: tótems (los reponen), enderpearls, telarañas, manzanas, pociones de curación y de mejora,
  y en Crystal PvP obsidiana + cristales del End (los colocan y los explotan).
- En combate se ignora la protección de otros plugins (WorldGuard...): bloques, telarañas, cristales, explosiones, PvP y perlas.
  Se puede apagar con match.override-protection: false.
- Al terminar la partida la arena se regenera sola: bloques puestos o destruidos, explosiones, telarañas, agua/lava, cristales y objetos sueltos.

## Rondas (PvP)
Todas las modalidades PvP (no las de entrenamiento de técnica) se juegan **al primero en ganar 3 rondas**: gana la partida quien llegue primero a 3 rondas ganadas
(no hay límite de rondas; si una ronda termina en empate no suma y se repite).
- Entre ronda y ronda la arena se regenera, cada jugador recibe de nuevo el mismo kit y vuelven las jaulas/vallas con una cuenta atrás corta.
  Los bots se crean de nuevo en cada ronda.
- Si se acaba el tiempo de una ronda, esa ronda es empate (no suma). Si tras todas las rondas hay igualdad, la partida es empate.
- Abandonar la partida antes de que acabe cuenta como derrota; puntos y recompensas se dan una sola vez, al final de la partida.
- El marcador se ve en la barra de acción y en el título de cada ronda.
- Configuración: `rounds` en cada modalidad de `modes.yml` (1 = sin rondas), `match.default-rounds`, `match.round-delay` y
  `match.round-countdown` en `config.yml`.

## Menú en la barra inferior (lobby)
En el mundo del lobby cada jugador recibe 6 ítems en la barra inferior (click derecho): Practicar contra bots, Buscar partida,
Crear party, Estadísticas, Ranking global y Configuración personal. Se desactiva con `hotbar.enabled: false` en config.yml.

## Scoreboard del lobby
Panel lateral con fecha, nombre, monedas (para cosméticos y títulos), partidas ganadas y perdidas. Solo se ve en el lobby, no dentro de una partida.
Cada jugador lo activa o desactiva en Configuración personal. Título, pie de página y números se cambian en la sección `scoreboard` de config.yml.

## Lobby
`/practice setlobby` define el lobby: los jugadores aparecen ahí al entrar al servidor y al reaparecer (`lobby.teleport-on-join`).
Todos tienen visión nocturna infinita y sin partículas (`lobby.night-vision`), también dentro de las partidas.

## Novedades v1.3.2
- Idiomas: en Configuración personal (botón del libro) cada jugador elige Español o English. Cambia menús, ítems del lobby, mensajes, títulos,
  barra de acción, scoreboard y resúmenes. Mensajes: `messages.yml` / `messages_en.yml`. Menús, modalidades, títulos y demás textos: diccionario `lang-en.yml`
  (agrega ahí la traducción de lo que crees tú). `language.default` en config.yml define el idioma de los jugadores nuevos.
- Barra del lobby: nuevo ítem de Cosméticos entre la party (huevo) y las estadísticas (libro).

## Famosos: jugar o espectear
Los jugadores con el permiso `craftwarpractice.famous` reciben, antes de que empiece cada partida (no en entrenamientos), un aviso con [Jugar] / [Espectear]
(también `/practice famous <play|spectate>`). Si no eligen en `famous.choice-seconds` segundos, juegan.
Si espectean, entran a la partida como espectadores sin penalización y su rival juega contra un bot (esa partida no cuenta para el ranking).
Si no queda ningún jugador humano, la partida se cancela.

## Cambios v1.3.3
- Al iniciar una partida el jugador siempre llega a la arena (se cierra el menú, se reintenta el teleport y durante la cuenta atrás se corrige a quien siga en el lobby).
- Arenas compartidas: cada combate repara lo suyo al terminar (ronda o partida) sin esperar al otro; los bloques de un combate no se ven ni se rompen (ni por explosiones) en el otro.
- Valla/jaula cerrada durante toda la cuenta atrás: solo se abre al hacer click (también si el click cae en el hueco de la valla) o al terminar la espera.
- Al empezar el combate cada jaula/valla (la tuya y la del rival o bot) se cierra en cuanto su ocupante sale; quien siga dentro tras `match.cage.expel-seconds` (3) es sacado hacia el rival y su jaula se cierra.

### Zona y salida de la jaula
`/practice arena jaula <arena> <1|2> pos1|pos2|salida|info|borrar` (equipo 1 o 2):
- Párate dentro de la jaula en una esquina y usa `pos1`; ve a la esquina contraria (con altura) y usa `pos2`. Esa es la zona.
- Párate en el punto donde quieres que te saque y usa `salida` (guarda posición y mirada).
- Si no sigues dentro tras `match.cage.expel-seconds`, te lleva a la salida y la jaula/valla se cierra. Sin zona o salida se usa el cálculo automático.
- Se guarda en `cagezones.yml`.

### Corrección: combate fantasma / doble contador
- Un combate sin jugadores reales ya no cuenta como "arena compartida" y se cierra solo; antes dejaba un segundo contador, jugadores quietos, sin jaula ni expulsión y vallas que se abrían y volvían a subir.
- Un jugador no puede estar en dos combates a la vez, y cada jugador ve una sola barra de tiempo.
- Las vallas no se vuelven a subir si ya están arriba y se mantienen abajo durante la cuenta atrás hasta el click del jugador o el inicio.

## v1.3.6 — Arena "lobby"
- La arena llamada **`lobby`** es el lobby: aquí aparecen los jugadores (al entrar, al reaparecer y al terminar una partida). Si no existe, se crea sola al arrancar (dimensión vacía).
- **Los menús del inventario** (bots, buscar partida, party, cosméticos, estadísticas, ranking, configuración) **solo existen en la arena `lobby`**; en cualquier otro sitio se retiran.
- Spawn del lobby: `/practice arena setspawn lobby 1` (si no se define, aparecen en el centro de la dimensión). El scoreboard y la comida que no baja también aplican ahí.
- La arena `lobby` nunca se usa para partidas ni para mapas de modalidades.

## v1.3.5 — Nueva modalidad: Totem Pop
- Aparece en **Practice against bots** y en **Buscar partida** (es PvP 1v1, con cola).
- Kit: espada de diamante y **todo el inventario lleno de tótems** (más el de la mano izquierda).
- **Daño muy bajo** por golpe (`damage-multiplier: 0.25`) y sin retraso de golpe (`no-hit-delay`), para que dé tiempo a reponer el tótem tras cada pop.
- **El bot** (`totem-pop: true`) repone el tótem al instante (cada tick) y golpea muy rápido (mín. 14 CPS, 92 % de precisión, sin penalización por cooldown).
- Pierde la ronda quien gaste `win-pops` tótems (15 por defecto; `0` = sin límite). Se muestra en la barra de acción como `Tótems x/15`.
- Nuevas opciones en `modes.yml`: `totem-pop`, `win-pops`, `damage-multiplier`. Si tu `modes.yml` es de una versión anterior, la modalidad se añade sola al arrancar.

## v1.3.4 — Nadie queda encerrado + arenas siempre limpias
### Jaulas y vallas
- **Causa del encierro:** la valla se volvía a cerrar ~0,7 s después de empezar a subir (la comprobación "ya salió" corría antes de que la valla terminara de abrirse, que tarda más que la jaula) y dejaba al jugador detrás de ella.
- Nada se cierra hasta que la jaula/valla termina de abrirse por completo (`gates.raise-ticks` + margen).
- En vallas, "ya salió" significa **haber cruzado el plano de la valla**, no estar lejos del spawn. No depende de la zona de jaula.
- Una valla o jaula no se cierra mientras alguien la toca; si pasado `expel-seconds` alguien sigue dentro, se le saca a un punto libre **antes** de cerrar. Si algo impide cerrar, la valla se queda abierta (nunca atrapa).
- Vigilante anti-atrapado durante los primeros 60 s de cada ronda: si alguien queda dentro de un bloque de valla o pared de jaula, se retira la pared / se le lleva a un punto libre.

### Reinicio de arenas
- **Causa de los restos (telarañas, agua):** al crear un combate en una arena cuyo combate anterior seguía en pantalla final, la arena no se reparaba hasta varios segundos después (o 30 s en arco/puntería). Ahora se repara antes de empezar el nuevo.
- Mientras se repara, el agua/lava no se propaga; hay 3 pasadas de comprobación (2, 20 y 60 ticks) por si algo vuelve a cambiar un bloque ya reparado.
- Nuevos cambios que se registran y revierten: fuego de mechero, agua+lava (piedra/obsidiana), bloques que caen (arena, grava) y pistones desactivados dentro de una partida.
- Barrido de restos sueltos al empezar/terminar y entre rondas: telarañas, fuego y agua/lava que fluye (config `match.sweep`).
- Recuperación tras caída o cierre inesperado del servidor: los bloques originales se guardan en `arena-recovery.yml` y se restauran al arrancar.
