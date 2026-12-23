# Third-party software

## Baritone 1.17.0

- Project: https://github.com/cabaletta/baritone
- Authors: leijurv, Brady and contributors
- License: GNU Lesser General Public License v3.0 (see `LICENSE`, and `COPYING.GPL` for the GPL it refers to)
- Source code of the exact version: https://github.com/cabaletta/baritone/tree/v1.17.0

Area Miner uses Baritone through its public API. The official, unmodified file
`baritone-api-fabric-1.17.0.jar` is shipped inside the Area Miner jar at
`META-INF/jars/`. It also contains `nether-pathfinder`, which Baritone itself ships.

You may replace it with your own version: Fabric Loader uses the newest compatible Baritone it
finds, so putting a newer (or modified, higher-versioned) build into your `mods` folder is enough.
You can also swap the file inside the Area Miner jar.
