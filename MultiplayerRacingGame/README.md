# Real-Time Multiplayer Racing Game Using Java Socket Programming

**Project Type:** Computer Networks Mini Project  
**Programming Language:** Java (JDK 21 LTS, Zero External Dependencies)  
**Networking:** Java TCP (`ServerSocket` / `Socket`) & UDP (`DatagramSocket` / `DatagramPacket`)  
**GUI & Graphics:** Java Swing & Java 2D (`Graphics2D`)  

---

## 1. Project Abstract

This project implements a real-time, top-down 2D multiplayer car racing game built on a genuine **authoritative Client-Server architecture** using **Java TCP and UDP Socket Programming**. Multiple independent Java desktop client applications connect over localhost or a Local Area Network (LAN) to a centralized multithreaded Java server. Critical session lifecycle operations—player registration, lobby synchronization, race countdown, lap/finish verification, final leaderboard results, and graceful disconnection handling—travel reliably over **TCP**. High-frequency driving controls and 30 Hz world-state snapshots travel over **UDP** with TCP-authenticated session tokens and sequence numbers to minimize latency and prevent out-of-order or spoofed updates. The server computes all car physics, track-boundary collisions, ordered checkpoints, and race rankings authoritatively, while clients render smooth 60 FPS Java 2D graphics on the Swing Event Dispatch Thread (EDT) without blocking on network I/O.

---

## 2. Project Introduction

Modern multiplayer games rely on core Computer Networks principles: transport-layer protocol selection (TCP vs. UDP), concurrent client handling via multithreading, message framing, latency hiding (client-side interpolation), and authoritative server validation. Standalone single-machine games cannot demonstrate these real-world distributed systems challenges.

**Socket Racers 2D** bridges Computer Networks theory and practical desktop software engineering by splitting the game into two independent executable components:
1. **`server.GameServer`**: A headless, multithreaded authoritative server listening on TCP (`5000`) and UDP (`5001`).
2. **`client.GameClient`**: A Java Swing / Java 2D desktop racing application with four interactive screens (`Main Menu`, `Multiplayer Lobby`, `Game Screen`, and `Results Screen`).

---

## 3. Problem Statement

Standalone racing games run game state locally in memory, which prevents multiple players on separate processes or separate computers from competing in a shared race and leaves game state vulnerable to client-side tampering. Conversely, naive networked implementations often freeze the GUI by performing blocking socket I/O on the UI thread, suffer from race conditions across concurrent client threads, or experience lag spikes when sending real-time positions solely over TCP.

There is a need for a beginner-friendly yet architecturally sound multiplayer racing application that:
- Separates networking, game physics, and UI cleanly.
- Uses **TCP** for reliable control messages and **UDP** for low-latency real-time movement.
- Enforces **server-authoritative** physics, checkpoints, and winner detection.
- Handles mid-race player disconnections and server shutdowns gracefully.

---

## 4. Objectives

- Design and implement a genuine **Client-Server** multiplayer game using Java sockets (`ServerSocket`, `Socket`, `DatagramSocket`, `DatagramPacket`).
- Support **multiple simultaneous clients** using multithreading (`ExecutorService`, `ScheduledExecutorService`, `ConcurrentHashMap`).
- Build an **authoritative server** that validates inputs, simulates 2D car physics, prevents shortcut/reverse-lap cheating via ordered checkpoints, and computes live rankings and the winner.
- Develop a responsive **4-screen Java Swing & Java 2D UI** that never blocks the Swing Event Dispatch Thread.
- Demonstrate why **TCP** and **UDP** complement each other in real-time networked applications.

---

## 5. System Requirements

### Software Requirements
- **Operating System:** Windows 10 / Windows 11 (compatible with macOS/Linux with JDK 21)
- **Java Development Kit:** JDK 21 LTS (verified with `javac 21.0.2` / `java 21.0.2`)
- **Libraries / Frameworks:** Java Standard Edition only (`java.net`, `java.io`, `java.util.concurrent`, `javax.swing`, `java.awt`) — no external runtime dependencies required
- **IDE (Optional):** VS Code, IntelliJ IDEA, or Eclipse (includes `pom.xml` configured for Java 21)

### Hardware Requirements
- **Processor:** Dual-core CPU or higher (Intel Core i3 / AMD Ryzen 3 or equivalent)
- **RAM:** Minimum 4 GB (512 MB free for server + multiple client JVMs)
- **Display:** 1280×720 or higher resolution (window size `1180×720`)
- **Network:** Loopback (`127.0.0.1`) for local multi-client testing, or Wi-Fi / Ethernet LAN for multi-PC testing

---

## 6. System Architecture

Clients never communicate directly with one another (not peer-to-peer). All traffic flows through the central `GameServer`, which maintains the single source of truth (`PlayerRegistry`, `GameManager`, `GameLoop`).

```text
+-------------------+       TCP (Port 5000): JOIN, READY, START, RESULTS      +-------------------+
|  GameClient #1    | <=====================================================> |                   |
| (Swing + Java 2D) | <---- UDP (Port 5001): INPUT (30Hz) / STATE (30Hz) ---> |   GameServer      |
+-------------------+                                                         | (Authoritative)   |
                                                                              | - TCPServer       |
+-------------------+       TCP (Port 5000) + UDP (Port 5001)                 | - UDPHandler      |
|  GameClient #2    | <=====================================================> | - PlayerRegistry  |
| (Swing + Java 2D) |                                                         | - GameManager     |
+-------------------+                                                         | - GameLoop (30Hz) |
                                                                              +-------------------+
+-------------------+       TCP (Port 5000) + UDP (Port 5001)                           ^
|  GameClient #3    | <=================================================================+
+-------------------+
```

### Multithreading Architecture
- **Server Threads:**
  1. `tcp-accept-thread`: Loops on `ServerSocket.accept()` in `TCPServer` and submits each accepted `Socket` to `clientExecutor`.
  2. `ClientHandler` pool threads: One thread per connected client blocking cleanly on `BufferedReader.readLine()`.
  3. `udp-receiver-5001`: Loops on `DatagramSocket.receive(...)` in `UDPHandler` for low-latency `UDP_HELLO` and `INPUT` packets.
  4. `server-game-loop` (`ScheduledExecutorService`): Runs every `33 ms` (~30 Hz) to step countdown, car physics, track collisions, checkpoints, rankings, and broadcast `STATE`.
- **Client Threads:**
  1. **Swing Event Dispatch Thread (EDT):** Renders `GamePanel` at ~60 FPS (`javax.swing.Timer(16, ...)`), handles keyboard bindings (`InputHandler`), and updates UI panels via `SwingUtilities.invokeLater`. Never performs socket I/O.
  2. `client-connect-worker`: Connects TCP off the EDT when clicking **Play** or **Join Multiplayer**.
  3. `tcp-client-reader`: Reads incoming TCP protocol lines (`WELCOME`, `LOBBY_UPDATE`, `RACE_START`, `COUNTDOWN`, `RACE_FINISH`, `PLAYER_LEFT`, `SERVER_SHUTDOWN`).
  4. `udp-receiver-<ephemeral>`: Receives 30 Hz `STATE` datagrams from the server.
  5. `client-input-sender`: Samples keyboard state every `33 ms` and transmits `INPUT` datagrams off the EDT.

---

## 7. Client-Server Communication Workflow

1. **Connection & Registration (TCP):**
   - Client connects to `<serverIP>:5000` and sends `JOIN|<playerName>`.
   - Server validates and deduplicates the name, assigns a unique `playerId`, car color (`0–7`), host flag (if first player), and random `sessionToken`.
   - Server replies with `WELCOME|<id>|<name>|<colorIndex>|<sessionToken>|<isHost>|<udpPort>` and broadcasts `LOBBY_UPDATE` to all clients.
2. **UDP Session Binding:**
   - Upon receiving `WELCOME`, the client opens an ephemeral `DatagramSocket` and sends `UDP_HELLO|<playerId>|<sessionToken>` to `<serverIP>:5001`.
   - The server verifies the token and source IP against the TCP session before binding that client's `(InetAddress, udpPort)`.
3. **Lobby & Race Start (TCP):**
   - Players toggle `READY|<true/false>`; server broadcasts `LOBBY_UPDATE`.
   - When the host clicks **Start Race**, client sends `START_RACE`. Server verifies `player.isHost()`, places cars on the starting grid, and broadcasts `RACE_START` + `COUNTDOWN|3`, `2`, `1`, `0` over TCP.
4. **Real-Time Racing (UDP):**
   - Clients send `INPUT|<playerId>|<token>|<seq>|<up>|<down>|<left>|<right>` every `33 ms` over UDP.
   - Server steps `GameManager` physics, validates sequential checkpoints (`East -> North -> West -> Finish`), updates rankings, and broadcasts `STATE|<seq>|<phase>|<elapsedMs>|<totalLaps>|<players...>` at 30 Hz over UDP (with automatic TCP fallback if unbound).
5. **Race Completion & Restart (TCP):**
   - When the first car completes all laps, the server stops the race, ranks all players, and reliably broadcasts `RACE_FINISH|<winnerName>|<elapsedMs>|<totalLaps>|<rankings...>` over TCP.
   - All clients transition to `ResultsPanel`. Clicking **Play Again** (host) sends `RESTART_RACE`, returning everyone to `LobbyPanel`.

---

## 8. TCP and UDP Explanation

| Feature | TCP (`ServerSocket` / `Socket`) | UDP (`DatagramSocket` / `DatagramPacket`) |
| :--- | :--- | :--- |
| **Connection Model** | Connection-oriented byte stream | Connectionless datagrams |
| **Reliability & Order** | Guaranteed delivery, strict ordering | Best-effort; packets can drop or reorder |
| **Why Used Here** | Missing a `WELCOME`, `COUNTDOWN`, `PLAYER_LEFT`, or `RACE_FINISH` message breaks game state | Position snapshots expire in 33 ms anyway; retransmitting old coordinates causes lag spikes (head-of-line blocking) |
| **Safety Measures** | `TCP_NODELAY`, delimiter sanitization, synchronized `PrintWriter` sends | `sessionToken` + TCP IP verification, server-authoritative physics, sequence numbers (`seq > lastSeq`) to drop stale packets |

---

## 9. Module and Class Descriptions

### Root (`src/`)
- [Main.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/Main.java) — Unified CLI launcher supporting `server` and `client` modes while keeping both components independently runnable.

### Models (`src/model/`)
- [Player.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/model/Player.java) — Holds player ID, name, color index, session token, lobby flags (`ready`, `host`, `connected`), bound UDP endpoint, and authoritative race state (`x`, `y`, `angle`, `speed`, `lap`, `nextCheckpoint`, `finished`, `finishTimeMs`, `rank`).
- [PlayerInput.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/model/PlayerInput.java) — Thread-safe container for keyboard flags (`up`, `down`, `left`, `right`) and monotonic sequence number.
- [GameState.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/model/GameState.java) — Snapshot of race phase (`LOBBY`, `COUNTDOWN`, `RACING`, `FINISHED`), countdown seconds, elapsed time, total laps, winner name, and player list.
- [GameMessage.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/model/GameMessage.java) — Immutable parsed protocol message (`type` + field list).
- [TrackConfig.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/model/TrackConfig.java) — Single source of truth for world size (`900×650`), outer/inner track boundaries, finish-line coordinates, and car dimensions.

### Networking (`src/network/`)
- [MessageProtocol.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/network/MessageProtocol.java) — Wire protocol constants, UTF-8 delimiter encoding/parsing, BOM stripping, and player-name sanitization.
- [TCPServer.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/network/TCPServer.java) — Wraps `ServerSocket` bound to `0.0.0.0`, configures `SO_REUSEADDR` and `TCP_NODELAY`, and dispatches accepted sockets.
- [TCPClient.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/network/TCPClient.java) — Wraps `Socket` with connection timeout, thread-safe writes, and a background `tcp-client-reader` thread.
- [UDPHandler.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/network/UDPHandler.java) — Reusable `DatagramSocket` wrapper for sending and receiving UTF-8 UDP datagrams on a background receiver thread.

### Server (`src/server/`)
- [GameServer.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/server/GameServer.java) — Main server entry point coordinating `TCPServer`, `UDPHandler`, `PlayerRegistry`, `GameManager`, `GameLoop`, console commands (`players`, `quit`), and shutdown hooks.
- [ClientHandler.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/server/ClientHandler.java) — Per-client `Runnable` reading TCP lines, forwarding validated commands, and cleaning up on disconnect.
- [PlayerRegistry.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/server/PlayerRegistry.java) — Thread-safe `ConcurrentHashMap` registry assigning unique IDs, unique names, distinct colors, session tokens, and automatic host promotion.
- [GameManager.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/server/GameManager.java) — Authoritative car physics, smooth rounded-rectangle wall sliding, car-to-car separation, ordered checkpoint/lap validation, and track-progress ranking.
- [GameLoop.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/server/GameLoop.java) — 30 Hz `ScheduledExecutorService` loop managing countdown, physics stepping, winner detection, and `STATE` / `RACE_FINISH` broadcasts.

### Client (`src/client/`)
- [GameClient.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/client/GameClient.java) — Client entry point (Swing GUI by default, or `--cli` for terminal testing) managing TCP + UDP sockets, session state, background input loop, and `ClientListener` events.
- [GameWindow.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/client/GameWindow.java) — Main `JFrame` using `CardLayout` to switch between the 4 screens and marshal network callbacks onto the Swing EDT.
- [MenuPanel.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/client/MenuPanel.java) — Screen 1: Main Menu (`Player Name`, `Server IP`, `Port`, `Play`, `Join Multiplayer`, `Exit`).
- [LobbyPanel.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/client/LobbyPanel.java) — Screen 2: Multiplayer Lobby (connected roster table, connection status, `Ready`, host-only `Start Race`, `Disconnect`).
- [GamePanel.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/client/GamePanel.java) — Screen 3: Java 2D circuit track, interpolated car rendering, countdown overlay, lap/timer/speed/position HUD, and live leaderboard.
- [ResultsPanel.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/client/ResultsPanel.java) — Screen 4: Winner announcement, final rankings table, completion times, `Play Again`, and `Return to Menu`.
- [InputHandler.java](file:///c:/Users/mithun/Desktop/cn/MultiplayerRacingGame/src/client/InputHandler.java) — Captures Arrow keys and `WASD` using Swing `WHEN_IN_FOCUSED_WINDOW` key bindings.

---

## 10. Installation & Execution Instructions

### 1. Compile the Project
Open PowerShell inside `MultiplayerRacingGame`:

```powershell
cd c:\Users\mithun\Desktop\cn\MultiplayerRacingGame
mkdir out -Force | Out-Null
$files = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac -d out $files
```

*(You can also open the folder in IntelliJ IDEA / Eclipse / VS Code using the included `pom.xml`.)*

### 2. Start the Central Server (Terminal 1)
```powershell
java -cp out server.GameServer 5000
```
- Default ports: **TCP `5000`**, **UDP `5001`**.
- Optional lap count override for quick demos: `java -Dracing.laps=1 -cp out server.GameServer 5000`.
- Server console commands: `players` (lists connected racers), `quit` (graceful shutdown).

### 3. Start Multiplayer Clients (Terminals 2, 3, 4...)
```powershell
java -cp out client.GameClient
```
*(Or headless terminal mode for testing: `java -cp out client.GameClient --cli 127.0.0.1 5000 Player1`.)*

### 4. Playing Across Separate Computers on the Same LAN
1. Note the **LAN IP** printed in the server terminal (e.g., `10.23.219.4`).
2. On the server PC, allow **TCP port `5000`** and **UDP port `5001`** through Windows Defender Firewall for Private networks.
3. On each client PC, enter the server's LAN IP and port `5000`, enter your player name, and click **Join Multiplayer**.

### Controls
- `UP` or `W`: Accelerate
- `DOWN` or `S`: Brake / Reverse
- `LEFT` / `RIGHT` or `A` / `D`: Steer

---

## 11. Testing Results

The compiled application (`22` Java source files on Java `21.0.2`) was tested end-to-end across automated integration suites and multi-process runs:

| Test ID | Scenario | Status | Verified Result |
| :--- | :--- | :--- | :--- |
| **TEST 1** | Start server successfully | **PASS** | Bound `TCP 0.0.0.0:5000` and `UDP 0.0.0.0:5001`; displayed localhost and LAN IP. |
| **TEST 2** | Connect one client | **PASS** | Client received `WELCOME` and `LOBBY_UPDATE`. |
| **TEST 3** | Connect 3+ clients simultaneously | **PASS** | 3 clients connected concurrently (`127.0.0.1` and LAN IP `10.23.219.4`). |
| **TEST 4** | Verify all players appear in lobby | **PASS** | All 3 players appeared with synced `[READY]` status and distinct colors. |
| **TEST 5** | Start a race | **PASS** | Non-host `START_RACE` rejected; host start triggered `3-2-1-GO!` countdown -> `RACING`. |
| **TEST 6** | Movement sync across clients | **PASS** | `Racer1` UDP inputs updated `Racer2`'s `GameState` over UDP (`isUdpActive() == true`). |
| **TEST 7** | Lap counting & finish line | **PASS** | 2-lap race incremented `lap 1 -> 2`, rejected reverse/shortcut crossings, and detected finish line. |
| **TEST 8** | Server calculates winner | **PASS** | Server broadcast `RACE_FINISH` (`Winner=Racer2`, `14176 ms`) and `RESTART_RACE` returned to lobby. |
| **TEST 9** | Mid-race client disconnect | **PASS** | Disconnecting `Racer1` (host) mid-race emitted `PLAYER_LEFT`, promoted `Racer2` to host, and kept race running. |
| **TEST 10** | Graceful server shutdown | **PASS** | `quit` delivered `SERVER_SHUTDOWN` notice and clean `onDisconnected` to connected clients. |
| **TEST 11** | Multiple clients on same PC | **PASS** | 3 separate OS `client.GameClient` processes connected simultaneously and toggled `[READY]`. |
| **TEST 12** | Separate PCs on same LAN | **NOT RUN (Single-PC Env)** | Connecting via the machine's LAN IPv4 (`10.23.219.4`) succeeded locally; two-physical-PC testing requires a second computer on the same LAN. |

Additional verified checks:
- **Swing & Java 2D Render Check:** Verified `GameWindow`, all 4 panels, `InputHandler`, and offscreen `GamePanel` rendering on the Swing EDT without exceptions.
- **UDP Security Check:** Verified raw spoofed UDP `INPUT` packets with invalid `sessionToken` are rejected and out-of-order stale sequence numbers (`seq=5` after `seq=20`) are ignored.

---

## 12. Advantages and Limitations

### Advantages
- **Genuine Socket Programming:** Uses standard `ServerSocket`, `Socket`, `DatagramSocket`, and `DatagramPacket` with zero black-box frameworks.
- **Cheat-Resistant Authoritative Server:** Clients cannot forge coordinates, skip laps, or spoof another player's inputs.
- **Smooth Hybrid Networking:** Combines TCP reliability for critical events with low-latency UDP for 30 Hz racing updates and 60 FPS client interpolation.
- **Beginner-Friendly & Portable:** Pure Java 21 standard library with readable text protocol and clear separation of `model`, `network`, `server`, and `client`.

### Limitations
- Single fixed oval circuit track (no track selector UI yet).
- No persistent database storage for historical lap records (SQLite optional enhancement not enabled in base scope).
- Requires manual firewall port allowance (`TCP 5000`, `UDP 5001`) when hosting across separate Windows PCs on a LAN.

---

## 13. Future Scope / Enhancements

1. **SQLite Race History & Leaderboard Persistence:** Store best lap times, win counts, and player statistics in an embedded SQLite database.
2. **Multiple Selectable Tracks & Obstacles:** Support figure-8, hairpin circuits, boost pads, and lap-time ghost replays.
3. **Audio & Visual Polish:** Add engine/collision sound effects in `resources/sounds/` and custom car sprites in `resources/images/`.
4. **Client-Side Prediction & Reconciliation:** Predict local car motion immediately on keypress and reconcile smoothly with authoritative server snapshots for high-latency networks.
5. **UDP Ping/Latency Meter:** Display live round-trip ping (`ms`) per player in the HUD.
