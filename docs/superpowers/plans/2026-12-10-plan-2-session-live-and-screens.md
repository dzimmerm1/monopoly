# Lanco Landlords: Plan 2 of 3, Session, Live Updates and Phone Screens

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Friends can start a game, join with an invite code, and play a full game of Lanco Landlords on their phones, with the server as referee and each phone seeing only its own cash.

**Architecture:**
- **`com.landlord.session`** (plain Java plus CDI annotations): the game registry, lobby seats, seat tokens, one lock per game, per-player views and the public notice text. It drives the Plan 1 engine (`Game.apply`, `Game.tick`, `Game.legalActions`).
- **`com.landlord.live`**: the WebSockets Next endpoint `/ws/games/{code}`. It turns JSON from phones into engine `Command`s, and after every change sends each connected player their own view. A scheduler calls `tick` once a second.
- **`com.landlord.web`**: JSF/PrimeFaces pages and backing beans for starting, joining and the lobby. The game page itself is a PrimeFaces shell (layout, dialogs, settings menu) driven by plain JavaScript over the WebSocket.
- **Front end** (`src/main/resources/META-INF/resources/`): `js/ll-client.js` (connection, state, dialogs, screens) and `js/board.js` (the SVG board, pawns, dice, houses, highlighting), plus `css/lanco.css` and `img/pawns.svg`.

**Tech Stack:**
- Everything from Plan 1: JDK 25, Quarkus **3.40.2**, `quarkus-primefaces` **4.16.4** (PrimeFaces **16.0.4**), `quarkus-websockets-next`, `quarkus-jackson`, PrimeFlex **3.3.1**, JUnit 5, AssertJ.
- Added here: `org.primefaces:primefaces-themes` **16.0.4** (it holds `saga-blue` and `arya-blue`; the core jar only has `saga-blue`), and `io.quarkus:quarkus-scheduler` (version from the Quarkus BOM).
- No JavaScript build step, framework or npm. Plain ES2022 modules served as static files.

**Spec:** `docs/spec.md`. Every task implicitly includes the spec sections it names.

**The series:**
- Plan 1 (done, merged in dzimmerm1/monopoly#1): skeleton and rules engine, milestones 1–3.
- Plan 2 (this one): session, WebSocket and phone screens, milestones 4–5.
- Plan 3: Playwright end-to-end tests, container and deploy, milestones 6–7.

## Global Constraints

- **Versions:** as in Tech Stack. Don't move to Quarkus 4.x. Run builds through `.\mvnw.cmd`.
- **Packages:** `rules` still imports only `java.*` (the existing `RulesPurityTest` keeps guarding it). `session` may import `rules`, `board`, `jakarta.*` CDI annotations and `java.*`, but not Quarkus, Vert.x, JSF or Jackson. `live` and `web` may import anything.
- **Cash privacy (spec §4.4, §10):** no message to a phone ever contains another player's balance. A view carries exactly one cash amount, the receiving player's own (`yourCash`). The only exception is the `GameOver` results. The automated check is in Task 6.
- **The server decides:** phones never decide legality. Every command goes through `Game.apply`, which re-checks it. Buttons and highlights come only from the view's `legal` field.
- **Players and codes (spec §4.1):**
  - 2 to 6 players.
  - Nicknames are 1–16 characters after trimming, unique within a game, compared ignoring case.
  - Pawn icons are the seven in `Pawn`, one player each.
  - Invite codes are 5 characters from the alphabet `ABCDEFGHJKMNPQRSTUVWXYZ23456789` (no 0/O, 1/I/L).
  - Joining closes when the game starts or when 6 players are in.
- **Seat tokens (spec §9.5):** 128 random bits from `SecureRandom`, base64url without padding. Stored in the cookie `ll_seat_<CODE>` with `Path=/`, `HttpOnly`, `SameSite=Strict`, `Max-Age` 6 hours. A removed player's token stops working.
- **Timing:**
  - The server ticks each game in progress once a second.
  - Idle or finished games are removed after **6 hours** (spec §9.8).
  - Deadlines go to phones as ISO-8601 instants, with `serverNow` in every message so phones correct for clock skew.
- **Theme (spec §4.6):** Saga (`saga-blue`) in light mode, Arya (`arya-blue`) when the phone is in dark mode. Accents: barn red `#9B2F2F` (primary), field green `#4F7942` (secondary), cream `#F5EFE0` (board), dark brown `#3B2F2A` (ink), harvest gold `#D9A21B` (countdowns and highlight glow). The board stays cream in dark mode.
- **Phones (spec §9.7, §10):** tap targets at least 44 px. Current Safari on iOS and Chrome on Android, plus desktop browsers. Upright and sideways layouts.
- **Copy:** notice text follows spec §8 and the examples in §5–§7 word for word where the spec gives them. No notice ever mentions a remaining balance.
- **Artwork:** pawn icons, dice, house and hotel icons are our own SVG drawings.
- **Windows:** commands in PowerShell form. CI keeps running `./mvnw -B verify` on Linux.

## Review Focus

The spec implies these cases, but its examples don't exercise them. Each gets a test in the task named:

1. **Cash leaking through any channel:** a view, an event, a notice, a rejection reason, or the trade's hidden checks. For example, a trader learning their partner is short because a rejection reached them. Only the receiving player's own cash may appear, apart from final results. (Tasks 3, 4, 6)
2. **The same seat on two tabs, or reconnecting mid-turn:** both connections get views, either may act, and closing one doesn't mark the player away. (Task 6)
3. **Two phones acting at the same instant:** commands for one game run one at a time, and every phone ends on the same version. (Task 5)
4. **A removed player's phone:** its socket is closed with "You were removed from the game", its token can't reconnect, and the host role moves on if needed. (Tasks 5, 6)
5. **Countdowns on a phone whose clock is wrong:** the countdowns follow the server's deadlines, corrected by `serverNow`, not the phone's clock. (Task 8, checked by hand because Plan 2 has no JavaScript test runner; Plan 3's Playwright suite adds an automated check by overriding the browser clock.)

---

## File Structure

```
src/main/java/com/landlord/
  session/
    InviteCodes.java        invite code generator (injected Random)
    SeatTokens.java         128-bit token generator
    Seat.java               record: lobby seat
    LobbySeatView.java      record: lobby row for the page
    GameSession.java        one game: lobby, start, commands, tick, lock, version, notices
    GameRegistry.java       @ApplicationScoped: code -> session, token lookup, cleanup
    GameFactory.java        @ApplicationScoped: board, decks, dice, shuffler (replaceable in tests)
    ClockProducer.java      @ApplicationScoped producer of InstantSource
    PlayerView.java         records: the per-player snapshot (+ nested views)
    ViewBuilder.java        Game + seats -> PlayerView for one player
    BoardView.java          record: static board data for phones
    Notices.java            Event -> public notice text
    Update.java             record: result of a command or tick (who gets what)
    JoinException.java      lobby refusals
  live/
    ClientMessage.java      sealed JSON commands from phones
    ServerMessage.java      sealed JSON messages to phones
    GameSocket.java         @WebSocket(path = "/ws/games/{code}")
    Broadcaster.java        sends each connection its own view
    Ticker.java             @Scheduled every 1s
    EventJson.java          engine Event -> {"type": ..., fields}
  web/
    HomeBean.java           start a game / join a game
    LobbyBean.java          lobby list, host Start and Remove
    SeatCookies.java        set/read the ll_seat_<CODE> cookie
src/main/resources/META-INF/resources/
  index.xhtml               start and join
  lobby.xhtml               lobby
  game.xhtml                game shell, dialogs, settings
  WEB-INF/templates/main.xhtml   shared head: themes, PrimeFlex, lanco.css
  css/lanco.css
  img/pawns.svg
  js/ll-client.js  js/board.js  js/screens.js
```

---

### Task 1: Themes, accents and page template

**Files:**
- Modify: `pom.xml`, `src/main/resources/META-INF/web.xml`, `src/main/resources/META-INF/resources/index.xhtml`, `src/test/java/com/landlord/SkeletonTest.java`
- Create: `src/main/resources/META-INF/resources/WEB-INF/templates/main.xhtml`, `src/main/resources/META-INF/resources/css/lanco.css`

**Interfaces:**
- Produces: the Facelets template `/WEB-INF/templates/main.xhtml` with `ui:insert` points `title` and `content` and an optional `scripts`. Every page in later tasks uses it.

- [ ] **Step 1: Write the failing tests.** In `SkeletonTest`, replace `homePageUsesSagaTheme` with:
  - `homePageLoadsSagaAndDarkArya`: the body contains `primefaces-saga-blue`, and contains `primefaces-arya-blue` on a `<link` with `media="(prefers-color-scheme: dark)"`.
  - `themeCssIsServed`: GET the href of both theme links (extract them from the page with a regex on `href="([^"]*theme.css[^"]*)"`) returns 200.
  - `lancoCssIsServedAndLinked`: the page links `css/lanco.css`, and GET `/css/lanco.css` returns 200 and contains `#9B2F2F`.
- [ ] **Step 2: Run them.** `.\mvnw.cmd test -Dtest=SkeletonTest`. Expected: FAIL (no arya link, no lanco.css).
- [ ] **Step 3: Implement.**
  - Add `org.primefaces:primefaces-themes:16.0.4` and `io.quarkus:quarkus-scheduler` to `pom.xml`. Check with `.\mvnw.cmd dependency:tree -Dincludes=org.primefaces` that core PrimeFaces is 16.0.4, so the two match.
  - Set `primefaces.THEME` to `saga-blue`.
  - The template's `h:head`: viewport meta `width=device-width, initial-scale=1, viewport-fit=cover`, PrimeFlex, then `<link rel="stylesheet" href="#{resource['primefaces-arya-blue:theme.css']}" media="(prefers-color-scheme: dark)"/>` (PrimeFaces adds Saga itself), then `css/lanco.css` last.
  - `lanco.css`: set the accent colors from Global Constraints as custom properties (`--ll-red`, `--ll-green`, `--ll-cream`, `--ll-ink`, `--ll-gold`) and map them onto PrimeFaces' own variables (`--primary-color`, `--primary-color-text`, focus ring) so default buttons are barn red, `.ui-button-success` is field green, and `.ll-countdown` uses harvest gold. Set `min-height: 44px` on `.ui-button` and on `.ll-tap`.
  - Move `index.xhtml` onto the template (its content still says "Lanco Landlords").
- [ ] **Step 4: Run the tests.** Expected: PASS. Then run `.\mvnw.cmd quarkus:dev`, open http://localhost:8080/index.xhtml, switch the OS between light and dark mode, and check that the page background follows (Saga light, Arya dark) and a sample `p:commandButton` is barn red.
- [ ] **Step 5: Commit.** `git commit -m "feat(web): Saga/Arya themes with Lancaster accents and page template"`

---

### Task 2: Lobby: codes, tokens, seats and starting

**Files:**
- Create: `session/InviteCodes.java`, `session/SeatTokens.java`, `session/Seat.java`, `session/LobbySeatView.java`, `session/JoinException.java`, `session/GameFactory.java`, `session/ClockProducer.java`, `session/GameSession.java`, `session/GameRegistry.java`
- Test: `src/test/java/com/landlord/session/LobbyTest.java`, `src/test/java/com/landlord/session/SessionFixture.java`, `src/test/java/com/landlord/rules/RulesTestAccess.java`

**Interfaces:**
- Consumes: `Game.start(Board, Map<DeckType, List<Card>>, List<Game.NewPlayer>, PlayerId host, Dice, Shuffler, Instant)`, `BoardLoader.loadBoard("boards/lancaster.json")`, `BoardLoader.loadCards("boards/lancaster-cards.json", board)`, `Pawn`, `PlayerId`.
- Produces:
  - `InviteCodes(RandomGenerator random)` with `String next()`.
  - `SeatTokens(SecureRandom random)` with `String next()`.
  - `record Seat(PlayerId id, String nickname, Pawn pawn, String token)`.
  - `record LobbySeatView(PlayerId id, String nickname, Pawn pawn, boolean host)`.
  - `class JoinException extends RuntimeException` (message shown to the user).
  - `@ApplicationScoped class GameFactory` with `Board board()`, `Map<DeckType, List<Card>> decks()` (loaded once), `Dice dice()`, `Shuffler shuffler()` (random by default; tests swap the bean with `@io.quarkus.test.Mock` in Task 6), and `RandomGenerator random()`.
  - `@ApplicationScoped class ClockProducer` with `@Produces @ApplicationScoped InstantSource clock()` returning `InstantSource.system()`.
  - `GameSession`:
    - `enum Status { LOBBY, PLAYING, OVER }`
    - `GameSession(String code, GameFactory factory, SeatTokens tokens, Instant now)`
    - `Seat join(String nickname, Pawn pawn, Instant now)` throws `JoinException`
    - `void removeFromLobby(String hostToken, PlayerId who, Instant now)`
    - `void start(String hostToken, Instant now)`
    - `String code()`, `Status status()`, `List<LobbySeatView> lobby()`, `Set<Pawn> takenPawns()`, `Optional<Seat> seatByToken(String token)`, `PlayerId host()`, `Instant lastActivity()`, `long version()`, `Optional<Game> game()`
  - `@ApplicationScoped GameRegistry`:
    - `GameSession create(String nickname, Pawn pawn)`, which returns the session; its first seat is the host
    - `Optional<GameSession> find(String code)`, case-insensitive
    - `Collection<GameSession> all()`
    - `void removeIdle(Instant now)`
  - `PlayerId`s are `p1`, `p2`, … in join order.
  - **Test support:** `RulesTestAccess` (test sources, package `com.landlord.rules`) is a `public final` class of static wrappers over `Game`'s package-private test hooks: `setCash(Game, PlayerId, int)`, `setPosition(Game, PlayerId, int)`, `giveDeed(Game, int space, PlayerId, int buildings, boolean mortgaged)`, `openDebt(Game, PlayerId debtor, PlayerId creditor, int amount, Instant)`. Session, live and web tests use it instead of widening the hooks in production code.

- [ ] **Step 1: Write the failing tests.** `SessionFixture` builds a `GameSession` with a real `GameFactory` whose dice and shuffler are replaced by `ScriptedDice` and `IdentityShuffler` (from Plan 1's test sources), and a fixed `Random(42)` for codes. Tests in `LobbyTest`:
  - `codesAvoidLookAlikes`: 1000 codes are all 5 characters from the alphabet in Global Constraints.
  - `tokensAre128BitAndDistinct`: 100 tokens are distinct and decode (base64url) to 16 bytes.
  - `creatorIsHost`
  - `nicknameMustBeUniqueIgnoringCase`: "Dean" then "dean " gives `JoinException` "That nickname is taken."
  - `nicknameLength`: blank and 17-character names are refused.
  - `pawnTakenOnce`: a second DUCK gives "That icon is taken.", and `takenPawns()` lists the DUCK.
  - `sixPlayersMax`: the 7th join gives "This game is full."
  - `noJoiningAfterStart`: "This game has already started."
  - `startNeedsTwoToSix` and `onlyHostStarts`
  - `hostRemovesInLobby`: the removed player's pawn is free again, and the host can't remove themselves.
  - `startRandomizesOrderAndKeepsHost`: with a seeded random, the engine's player order is a permutation of the seats, and `game().host()` is the host's `PlayerId`.
  - `registryFindsCaseInsensitively` and `registryRemovesIdleAfterSixHours`: a session with `lastActivity` 6 h 1 min ago is removed, one at 5 h 59 min stays.
- [ ] **Step 2: Run them.** `.\mvnw.cmd test -Dtest=LobbyTest`. Expected: FAIL (classes missing).
- [ ] **Step 3: Implement.** Turn order is the seats shuffled with `Collections.shuffle(list, factory.random())`. Every successful lobby change bumps `version` and `lastActivity`. `GameRegistry` retries code generation on a collision. `GameSession` holds a `ReentrantLock`; every public mutator takes it.
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(session): lobby, invite codes, seat tokens and start"`

---

### Task 3: Per-player views and board data

**Files:**
- Create: `session/PlayerView.java`, `session/BoardView.java`, `session/ViewBuilder.java`
- Test: `src/test/java/com/landlord/session/ViewBuilderTest.java`

**Interfaces:**
- Consumes: `Game` accessors (`players()`, `deeds()`, `current()`, `phase()`, `bankHouses()`, `bankHotels()`, `lastRoll()`, `pendingDouble()`, `turnDeadline()`, `rentWindow()`, `debt()`, `trade()`, `pendingMortgageDecisions(PlayerId)`, `legalActions(PlayerId, Instant)`, `host()`), and `Seat`.
- Produces (all records; nullable where marked):
  - `PlayerView(long version, String code, Instant serverNow, Phase phase, PlayerId you, int yourCash, boolean youAreHost, PlayerId current, List<SeatInfo> players, List<DeedInfo> deeds, int bankHouses, int bankHotels, int[] lastRoll /*[0,0] before the first roll*/, boolean pendingDouble, Instant turnDeadline, DebtInfo debt /*nullable*/, TradeInfo trade /*nullable*/, RentWindow yourRentWindow /*nullable*/, LegalActions legal, List<String> recentNotices, List<Result> results /*nullable*/)`
  - nested: `SeatInfo(PlayerId id, String nickname, Pawn pawn, int position, boolean inJail, PlayerStatus status, boolean connected, boolean host, List<DeckType> jailCards)`, `DeedInfo(int space, PlayerId owner, int buildings, boolean mortgaged)`, `DebtInfo(PlayerId debtor, PlayerId creditor /*null = bank*/, int amount, String reason, Instant deadline)`, `TradeInfo(PlayerId trader, PlayerId partner, PlayerId awaiting, Instant deadline, Terms terms /*null unless you are trader or partner*/)`
  - `BoardView(List<SpaceInfo> spaces)` with `SpaceInfo(int index, String name, SpaceType type, ColorGroup group, int price, int houseCost, int mortgageValue)`, built once from `Board`.
  - `ViewBuilder.build(GameSession s, Game g, PlayerId viewer, Set<PlayerId> connected, Instant now): PlayerView`.
  - A removed or bankrupt viewer gets `legal = LegalActions.none(...)`; their own cash is still shown (0).

- [ ] **Step 1: Write the failing tests.**
  - `onlyOwnCash`: give p1 $1234 and p2 $987 (`RulesTestAccess.setCash`), build both views, and serialize each with a plain `ObjectMapper` (with `JavaTimeModule` and `Jdk8Module`). p1's JSON contains `1234` once, as `yourCash`, and never `987`; and the reverse. Walk the JSON tree to assert that `"yourCash"` is the only field named like `cash` anywhere.
  - `rentWindowOnlyForOwner`: after p1 lands on p2's property, p2's view has `yourRentWindow` and p1's and p3's don't (spec §6.2: the lander gets no reminder).
  - `tradeTermsOnlyForParties`: with p1 trading with p2 in a 3-player game, p3's `trade.terms` is null, while p1 and p2 see the terms.
  - `hiddenTradeCashCheck`: the partner who is short sees `legal.canAcceptTrade == false`. The trader's view has `trade.awaiting == partner` and nothing that differs from the case where the partner has enough cash, apart from `version`. Compare the two trader views field by field.
  - `boardViewMatchesBoard`: 40 spaces; space 9 is "Strasburg", price 120, house cost 50, mortgage value 60.
  - `spectatorView`: a bankrupt player gets no legal actions but still sees the board.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** `recentNotices` holds the last 20 notices from the session (Task 4 fills them; for now an empty list). `results` is set only when the phase is `GAME_OVER`.
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(session): per-player views with private cash"`

---

### Task 4: Public notices

**Files:**
- Create: `session/Notices.java`
- Test: `src/test/java/com/landlord/session/NoticesTest.java`

**Interfaces:**
- Consumes: every `Event` record from Plan 1, `Board`, and a `Function<PlayerId, String>` for nicknames.
- Produces: `Notices.text(Event e, Board board, Function<PlayerId, String> name): Optional<String>`, empty for events that need no notice (`TurnEnded`, `MortgageTransferFee`, `TradeCountered`).

The wording, where `Dean` is the actor and `Sam` the other player:

| Event | Notice |
|---|---|
| `DiceRolled` | `Dean rolled a 7.` (adds ` Doubles!` when d1 == d2) |
| `Moved` | none when it follows a roll; `Dean moved to Strasburg.` when the previous event was a `CardDrawn` |
| `Bought` | `Dean bought Strasburg.` |
| `Passed` | `Dean passed on Strasburg.` |
| `RentCalled` | `Sam called rent.` |
| `DebtPaid`, manual, rent | `Dean paid $35.` (together with the RentCalled notice this reads "Sam called rent. Dean paid $35.") |
| `DebtPaid`, automatic | `Dean didn't respond. $35 rent was paid automatically to Sam (sold 1 house, mortgaged Strasburg).` For bank debts: `$35 was paid automatically to the bank`. The bracket is omitted when `raisedBy` is empty. |
| `Built` | `Dean built 3 houses on the orange group.` (`1 house`, `a hotel`, `2 hotels`, and `3 houses and a hotel` when both) |
| `BuildingsSold` | `Dean sold 2 houses on the orange group.` |
| `Mortgaged` / `MortgagePaidOff` | `Dean mortgaged Strasburg.` / `Dean paid off the mortgage on Strasburg.` |
| `CardDrawn` | `Dean drew Market Day: "<card text>"` |
| `TaxPaid` | `Dean paid $180 County Tax.` |
| `WentToJail` / `LeftJail` | `Dean went to jail.` / `Dean got out of jail.` |
| `JailCardUsed` | `Dean used a Get out of jail free card.` |
| `TradeOpened` | `Dean and Sam are trading.` |
| `TradeDeclined` | `Sam declined the trade.` or `The trade offer to Sam expired.` |
| `TradeCompleted` | `Dean traded Strasburg and $200 to Sam for Lititz.` Lists join with commas and "and"; a jail card reads `a Get out of jail free card`; an empty side reads `nothing`. |
| `TurnStarted` | `Dean's turn.` |
| `TurnForfeited` / `TurnSkipped` | `Dean's turn was forfeited.` / `The host skipped Dean's turn.` |
| `PlayerRemoved` / `HostChanged` | `Dean was removed from the game.` / `Sam is now the host.` |
| `Bankrupt` | `Dean went bankrupt to Sam.` / `Dean went bankrupt to the bank.` |
| `GameOver` | `Game over. Sam wins!` |

- [ ] **Step 1: Write the failing tests.** One test per row, with the exact strings, using names `Dean` (p1) and `Sam` (p2). Add `noNoticeShowsABalance`: run a scripted game of about 30 commands through `GameSession` (or `Game` directly) with distinct cash values, collect every notice, and assert none contains any player's current cash amount as `$<cash>` (amounts that are also a rent, price or fee involved in the event are expected and allowed, so the test sets cash to values like $1237 and $1381 that no price matches).
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** `Notices` is a pure function. `GameSession` (from Task 5 on) appends each notice to a ring buffer of the last 20 and includes new ones in each `Update`.
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(session): public notices for every event"`

---

### Task 5: Commands, ticks, removal and the per-game lock

**Files:**
- Modify: `rules/Command.java`, `rules/Game.java` (one small addition), `session/GameSession.java`, `session/GameRegistry.java`
- Create: `session/Update.java`
- Test: `src/test/java/com/landlord/session/SessionCommandTest.java`, plus one test added to `src/test/java/com/landlord/rules/TimersHostTest.java`

**Interfaces:**
- Consumes: `Game.apply`, `Game.tick`, `Notices.text`, `ViewBuilder.build`.
- Produces:
  - **Rules addition:** `Command.Touch()`. Accepted only from the current player while the game isn't over, it has no effect and no events, so `afterAccepted` restarts the turn timer and resets the forfeit count (spec §5.7: opening Trade, Mortgage or Build, or tapping a property, counts as a move).
  - `record Update(long version, List<Event> events, List<String> notices, Set<PlayerId> removed, boolean changed)`.
  - On `GameSession`:
    - `Update command(String token, Command c, Instant now)` throws `RejectedException` (the reason goes only to the sender)
    - `Update tick(Instant now)`
    - `PlayerView viewFor(PlayerId id, Set<PlayerId> connected, Instant now)`
    - `void noteConnected(PlayerId id, boolean connected)`
  - `GameRegistry.seat(String code, String token): Optional<Seat>` returns empty for a removed player's token.

- [ ] **Step 1: Write the failing tests.**
  - In `TimersHostTest`: `touchRestartsTimerAndResetsForfeits`, where p1 forfeits once, then at the start of p1's next turn `Touch` at +20 s moves the deadline to +50 s and sets `consecutiveForfeits` to 0. `Touch` from a non-current player is rejected.
  - In `SessionCommandTest`:
    - `commandBumpsVersionAndReturnsNotices`
    - `rejectionChangesNothing`: the version is unchanged and the reason is `"not your turn"`.
    - `unknownOrRemovedTokenRejected`: after the host removes p2, p2's token gives `RejectedException("You were removed from the game")`, and `GameRegistry.seat` is empty.
    - `tickProducesForfeitNotice`
    - `statusOverAfterGameOver`
    - `concurrentCommandsSerialize` (Review Focus 3): 8 threads each send 50 `Touch`/`Roll` commands for the current player through a `CountDownLatch` start. No exception other than `RejectedException` occurs, and `version` equals 1 + the number of accepted commands.
    - `removedTriggersRemovedSet`: `Update.removed` contains the removed player, so `live` can close their sockets.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Under the lock: look up the seat by token, call `apply` (or `tick`), map events to notices, bump `version` only when something changed (a tick with no events changes nothing), update `lastActivity`, and set `Status.OVER` on `GameOver`. Views are built from the same locked state by `viewFor`, which also takes the lock.
- [ ] **Step 4: Run the tests.** `.\mvnw.cmd test "-Dtest=SessionCommandTest,TimersHostTest"`. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(session): commands, ticks and removal under a per-game lock"`

---

### Task 6: WebSocket endpoint, JSON protocol and the ticker

**Files:**
- Create: `live/ClientMessage.java`, `live/ServerMessage.java`, `live/EventJson.java`, `live/Broadcaster.java`, `live/GameSocket.java`, `live/Ticker.java`
- Modify: `src/main/resources/application.properties` (`%test.quarkus.scheduler.enabled=false`)
- Test: `src/test/java/com/landlord/live/GameSocketTest.java`, `src/test/java/com/landlord/live/TestClock.java`, `src/test/java/com/landlord/live/TestGameFactory.java`, `src/test/java/com/landlord/live/PhoneClient.java`

**Interfaces:**
- Consumes: `GameRegistry`, `GameSession.command/tick/viewFor`, `BoardView`, `Update`.
- Produces the **wire protocol**, which Tasks 7–12 rely on.
  - **Phone → server:** one JSON object per message, with `"type"`:
    - `roll`, `endTurn`, `buy`, `pass`, `callRent`, `payDebt`, `touch`
    - `build {"houses": {"6": 1, "8": 1}}`, `sellBuilding {"space": 9}`, `sellGroup {"group": "LIGHT_BLUE"}`
    - `mortgage {"space": 9}`, `payOff {"space": 9}`, `decideMortgage {"space": 9, "payOffNow": true}`
    - `payJailFine`, `useJailCard`
    - `proposeTrade {"partner": "p2", "terms": {...}}`, `acceptTrade`, `declineTrade`, `counterTrade {"terms": {...}}`
    - `skipTurn`, `removePlayer {"player": "p3"}`, `endGame`

    `terms` uses `Terms`' own field names (`giveSpaces`, `getSpaces`, `giveCash`, `getCash`, `giveJailCards`, `getJailCards`).
  - **Server → phone:** each has `"type"`:
    - `welcome {"you": "p1", "board": BoardView}`, sent once after the socket opens
    - `view {"view": PlayerView, "events": [EventJson...], "notices": [...]}`, after every change and right after `welcome`
    - `rejected {"reason": "..."}`, to the sender only
    - `removed {"message": "You were removed from the game"}`, then the socket closes
  - `EventJson.of(Event)` gives `{"type": "<record simple name>", ...record components}`.
  - `GameSocket`:
    - `@WebSocket(path = "/ws/games/{code}")`
    - `@OnOpen` reads the `Cookie` header from `connection.handshakeRequest()`, finds cookie `ll_seat_<CODE>`, and looks up the seat. If it's missing, unknown or removed, it closes with `CloseReason(4401, "not a player in this game")`. It stores `code` and `PlayerId` in `connection.userData()`.
    - `@OnTextMessage` takes a `String`, parses it with the injected `ObjectMapper`, and runs `GameSession.command`.
    - `@OnClose` updates the connected flags.
  - `Broadcaster.publish(GameSession s, Update u)` sends a `view` to every open connection of that game, each built for its own player. Connections of removed players get `removed` and are closed.
  - `Ticker`: `@Scheduled(every = "1s", concurrentExecution = SKIP)` runs `tick` on every `PLAYING` session and publishes changed updates, plus `registry.removeIdle(now)` once a minute.
  - Tests:
    - `TestClock` is an `@io.quarkus.test.Mock @ApplicationScoped InstantSource` with `set(Instant)` and `advance(Duration)`.
    - `TestGameFactory` is an `@io.quarkus.test.Mock` `GameFactory` with scripted dice (`push(int...)`) and an identity shuffler.
    - `PhoneClient` wraps `BasicWebSocketConnector`: it adds the cookie header, collects received messages into a `LinkedBlockingQueue<JsonNode>`, and has `send(String json)` and `JsonNode next(String type, Duration timeout)`.

- [ ] **Step 1: Write the failing tests** (`@QuarkusTest`):
  - `badTokenIsClosed`: a client without the cookie is closed with code 4401.
  - `welcomeThenView`: after connecting, the first message is `welcome` with 40 spaces, then a `view` whose `view.you` is the player.
  - `rollReachesEveryone`: 3 players connect; p1 sends `{"type":"roll"}`; all three receive a `view` with the same `version`, and the events include `DiceRolled`.
  - `rejectionOnlyToSender`: p2 sends `roll`; p2 gets `rejected` with "not your turn"; p1 and p3 receive nothing within 500 ms.
  - `noOtherCashInAnyMessage` (Review Focus 1): set distinct cash values ($1237, $1381, $1453) with `RulesTestAccess.setCash` on `session.game().orElseThrow()`, then play a scripted sequence that covers buying, calling rent, paying, building, a trade offer with a counter and a decline (the partner short of the asked cash), mortgaging, a card and a tick-driven forfeit. Assert that in every message to each phone, no JSON field anywhere is named `cash` except `view.yourCash`, and no other player's current cash appears as a number in `view`. Also check that `rejected` reasons a phone receives never mention another player.
  - `twoTabsSameSeat` (Review Focus 2): p1 connects twice; both get views; closing one leaves p1 `connected: true` in p2's view; closing both makes it `false`.
  - `reconnectGetsCurrentState`: disconnect p2, p1 rolls, p2 reconnects, and p2's first `view` has the new version.
  - `removedPhoneIsTold` (Review Focus 4): the host sends `removePlayer p3`; p3 receives `removed` and is closed; p3 reconnecting gets 4401.
  - `tickerDrivesForfeit`: advance the clock 31 s, call `Ticker.tickAll()` directly, and everyone sees the notice "Dean's turn was forfeited."
- [ ] **Step 2: Run them.** `.\mvnw.cmd test -Dtest=GameSocketTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** Mapping `ClientMessage` to `Command` is one `switch` in `ClientMessage.toCommand()`. A message that fails to parse gets `rejected {"reason": "unknown message"}`. Sending uses `connection.sendText(json)` and subscribes, logging failures. A slow phone must never block the lock: build all JSON under the session lock, then send after releasing it.
- [ ] **Step 4: Run the tests.** Expected: PASS. Then run the full suite with `.\mvnw.cmd verify`.
- [ ] **Step 5: Commit.** `git commit -m "feat(live): WebSocket protocol, per-player broadcast and ticker"`

---

### Task 7: Start, join and lobby pages

**Files:**
- Create: `web/HomeBean.java`, `web/LobbyBean.java`, `web/SeatCookies.java`, `src/main/resources/META-INF/resources/lobby.xhtml`, `src/main/resources/META-INF/resources/img/pawns.svg`
- Modify: `src/main/resources/META-INF/resources/index.xhtml`
- Test: `src/test/java/com/landlord/web/PagesTest.java`, `src/test/java/com/landlord/web/HomeServiceTest.java`

**Interfaces:**
- Consumes: `GameRegistry`, `GameSession.join/start/removeFromLobby/lobby/takenPawns`.
- Produces:
  - `img/pawns.svg`: one `<symbol>` per pawn with ids `pawn-DUCK`, `pawn-CAR`, `pawn-TOP_HAT`, `pawn-BATTLESHIP`, `pawn-DOG`, `pawn-WHEELBARROW`, `pawn-PENGUIN`, each in a 0 0 32 32 viewBox. Simple flat silhouettes of our own drawing, in the ink color, readable at 20 px.
  - `SeatCookies.write(String code, String token)` and `SeatCookies.read(String code): Optional<String>`, using `ExternalContext.addResponseCookie` with the attributes in Global Constraints.
  - Pages:
    - `/index.xhtml` has two PrimeFlex cards: **Start a game** (nickname, pawn picker, *New game*) and **Join a game** (invite code, nickname, pawn picker, *Join*).
    - The pawn picker is a `p:selectOneButton` of the seven icons. In Join, entering a 5-character code refreshes the picker by ajax, and taken icons are disabled (greyed).
    - Errors (`JoinException` messages, "No game with that code.") show in a `p:messages`.
    - Success redirects to `/lobby.xhtml?code=K7PQX`.
    - `/lobby.xhtml?code=…` shows the invite code large, with a copy button. The player list shows icons and names, with "(host)" for the host.
    - The host sees **Start** (enabled when 2–6 are in) and a remove button per other player.
    - A `p:poll` every 2 s refreshes the list; once the game has started, it redirects to `/game.xhtml?code=…`.
    - A visitor without a seat cookie for that code is redirected to `/index.xhtml`.
  - `HomeBean` and `LobbyBean` are thin. Their logic (validation, which page to go to) lives in small methods tested without JSF in `HomeServiceTest`.

- [ ] **Step 1: Write the failing tests.**
  - `PagesTest` (`@QuarkusTest`):
    - `indexHasStartAndJoin`: the GET body contains "Start a game", "Join a game" and all seven pawn names.
    - `lobbyWithoutCookieRedirects`: a GET of `/lobby.xhtml?code=ZZZZZ` ends at `index.xhtml`.
    - `pawnSpriteServed`: `/img/pawns.svg` returns 200 and has 7 `<symbol`.
  - `HomeServiceTest`: nickname trimming and the error messages pass through unchanged, and a code is upper-cased before lookup.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS. Then, by hand with `.\mvnw.cmd quarkus:dev`:
  - start a game in a normal window and join it from an InPrivate window and from a second browser
  - check that a taken icon greys out, that duplicate nicknames are refused, and that the host's Start moves all three windows to `game.xhtml` within 3 s

  `game.xhtml` may still be a blank placeholder at this point.
- [ ] **Step 5: Commit.** `git commit -m "feat(web): start, join and lobby pages with seat cookies"`

---

### Task 8: Game page shell and client state

**Files:**
- Create: `src/main/resources/META-INF/resources/game.xhtml`, `src/main/resources/META-INF/resources/js/ll-client.js`
- Modify: `css/lanco.css`, `web/LobbyBean.java` (the game page reuses the seat-cookie check)
- Test: `src/test/java/com/landlord/web/PagesTest.java` (add cases)

**Interfaces:**
- Consumes: the wire protocol from Task 6.
- Produces:
  - `game.xhtml` layout, using PrimeFlex:
    - **Upright** (`@media (orientation: portrait)`): player strip on top, board, status line ("Dean's turn"), your cash, action bar, notices.
    - **Sideways:** player column on the left, board in the middle, and on the right the status, cash, actions and notices.
  - Fixed element ids used by later tasks: `ll-players`, `ll-board`, `ll-status`, `ll-cash`, `ll-actions`, `ll-notices`, `ll-settings`.
  - PrimeFaces dialogs declared in the page with `widgetVar`s, whose content `ll-client.js` fills:
    - `buyDlg`: "Buy Strasburg for $120?", with Buy and Pass. Buy is disabled with "Not enough cash" when `legal.buyAffordable` is false.
    - `rentDlg`: for the lander, "Sam called rent. You owe $35 for Strasburg", a Pay button enabled by `legal.canPayDebt`, a 30-second countdown, and shortcuts to Mortgage, Sell buildings and Trade. Bank debts use the reason text.
    - `cardDlg`: deck name, card text, and OK for the drawer only. Everyone sees it.
    - `jailDlg`: for a jailed player before rolling: Pay $50, Use card, Roll.
    - `decisionDlg`: "Pay off the mortgage on Lititz now for $170, or keep it mortgaged?" for each pending decision.
    - `resultsDlg`: the final results table, in order, with each liquidation value.
    - `removedDlg`: "You were removed from the game", not closable.
  - `ll-client.js` (ES module) exports `LL` with:
    - `connect(code)`: opens `wss|ws://host/ws/games/{code}` and reconnects with backoff (1, 2, 4, 8 s, capped at 8 s), showing "Reconnecting…" while down.
    - `send(type, payload)`
    - `state`: the latest view, the board and the server time offset
    - `on(eventName, fn)`: events are `view`, `events`, `rejected`
    - `now()`: `Date.now()` corrected by `serverNow - receivedAt`, so countdowns follow server time (Review Focus 5)
  - Rendering from `view` only:
    - the player strip, with pawn icon, name, "away" when not connected, the current-turn outline in barn red, and a harvest-gold countdown next to whoever has a running timer (the turn timer for the current player, the debt timer for a debtor)
    - the status line
    - "Your cash: $1,500"
    - the action buttons. Upright: Trade, Mortgage, Build, and Roll / Roll again / End turn. Each is shown only when `legal` allows it, and Roll shows the 5-second countdown from `legal.rollAllowedAt`. *Call rent* is a prominent barn-red button whenever `yourRentWindow` is present.
    - the last 20 notices, newest first
  - A `rejected` message shows a PrimeFaces growl with the reason.

- [ ] **Step 1: Write the failing tests.** In `PagesTest`: `gamePageWithoutCookieRedirects`, and `gamePageHasShell`: with a valid cookie (create a session through the registry and pass the cookie on the request), the body contains every id above, every `widgetVar` listed and `js/ll-client.js`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Use no framework: build DOM nodes with `document.createElement`, and redraw the strip, status, cash, actions and notices from scratch on each `view`.
- [ ] **Step 4: Run the tests.** Expected: PASS. By hand, with three windows in `quarkus:dev`:
  - roll, buy, pass, end turn, call rent and pay all work
  - only the owner sees Call rent
  - only the current player sees the action buttons
  - set one computer's clock 2 minutes off, and its countdowns still match the others to within a second
  - reload a window mid-turn, and it comes back to the same state
- [ ] **Step 5: Commit.** `git commit -m "feat(web): game page shell, live client and dialogs"`

---

### Task 9: The SVG board, pawns and dice

**Files:**
- Create: `src/main/resources/META-INF/resources/js/board.js`
- Modify: `game.xhtml`, `js/ll-client.js`, `css/lanco.css`

**Interfaces:**
- Consumes: `BoardView`, `PlayerView`, and `events` from the wire protocol.
- Produces (`board.js` ES module):
  - `Board.mount(svgParent, boardView)` draws the board.
  - `Board.render(view)` draws pawns, houses, mortgage shading and ownership.
  - `Board.animate(events)` plays the dice and the pawn moves, and returns a Promise.
  - `Board.highlight(spaces: Set<number>, mode: 'trade'|'mortgage'|'build'|null)` dims every other space.
  - `Board.onTap(fn(spaceIndex))`.
  - Each space is a `<g data-space="9">` group, so Plan 3's Playwright tests can tap spaces by index.

Drawing rules (spec §2, §4.2, §4.6, §5.2, §5.6, §9.7):
- **Layout:** a square 1000×1000 viewBox with a cream background. Corners are 130 units, and the 9 spaces along each side are 82 units wide. Start is bottom-right, and play runs counter-clockwise as on the classic board (bottom row right to left, then up the left side, along the top, and down the right side).
- **Streets:** a color strip on the inside edge, using the group colors below, plus the name (wrapped, in ink, at least 11 units high) and the price. The routes get a road-sign icon, the utilities a bulb or tap, the card spaces a basket (Market Day) or a column (Town Hall), and the taxes a coin.
- **Group colors**, chosen to be distinct for color-blind players: brown `#8B5A2B`, light blue `#7FC8E8`, pink `#D4508C`, orange `#E8892B`, red `#C62828`, yellow `#F2D33C`, green `#2E8B57`, dark blue `#1F3A93`. The group name is printed small in each street's strip, so color is never the only clue.
- **Ownership:** a small pawn-color dot or owner pawn icon at the outer edge.
- **Houses and hotels:** small house icons (up to 4) on the strip; a larger hotel icon replaces them.
- **Mortgaged:** grey overlay with a diagonal stripe pattern.
- **Pawns:** `<use href="img/pawns.svg#pawn-DUCK">`, with several pawns on one space fanned out so none hides another. Jailed pawns sit in the inner jail cell, and visitors on the outer edge.
- **Dice (spec §5.2):** two dice roll across the board for about 800 ms and come to rest side by side in the centre, with the total in large numbers beneath and "Doubles, roll again" under it on doubles. They stay until the next roll. Then the pawn moves one space at a time, at 150 ms a step.
- **Zoom:** pinch-to-zoom and pan with pointer events on the SVG `viewBox` (scale 1×–3×), plus a double-tap to reset. Taps still work after zooming.
- **Dark mode:** the board keeps its cream background.

- [ ] **Step 1: Write the failing test.** In `PagesTest`, `boardScriptServed`: `/js/board.js` returns 200 and exports `mount`, `render`, `animate`, `highlight` and `onTap`.
- [ ] **Step 2: Run it.** Expected: FAIL.
- [ ] **Step 3: Implement.** `ll-client.js` queues incoming views while an animation plays, then renders the latest one, so a quick second roll can't tear the board.
- [ ] **Step 4: Run the test.** Expected: PASS. By hand, on a phone over Wi-Fi (spec §12, using `.\mvnw.cmd quarkus:dev "-Dquarkus.http.host=0.0.0.0"`) and in desktop devtools at 375×812, upright and sideways:
  - the board fills the width, every name is readable after zooming, and pinch-zoom works on iOS Safari and Android Chrome
  - the dice land in the centre with the total, and the pawn steps space by space
  - houses, hotels and mortgage stripes show on every phone
- [ ] **Step 5: Commit.** `git commit -m "feat(web): SVG board with pawns, dice, houses and zoom"`

---

### Task 10: Mortgage, Build and selling screens

**Files:**
- Create: `src/main/resources/META-INF/resources/js/screens.js`
- Modify: `game.xhtml` (dialogs `mortgageDlg`, `sellAllDlg`, `buildConfirmDlg`, `sellDlg`), `js/ll-client.js`

**Interfaces:**
- Consumes: `legal.mortgageable`, `legal.payOffable`, `legal.buildable`, `legal.sellable`, the view's deeds, `BoardView.houseCost` and `mortgageValue`, `Board.highlight` and `Board.onTap`.
- Produces: `Screens.open('mortgage'|'build'|'sell')` and `Screens.close()`. Opening a screen, and every tap in it, sends `touch`.

Behavior (spec §5.5, §5.6, §6.4):
- **Mortgage:**
  - The board dims, and `mortgageable ∪ payOffable` light up.
  - Tapping an unmortgaged street whose group has buildings first shows `sellAllDlg`: "Sell all 5 houses on the dark blue group for $500?". Confirming sends `sellGroup`, then continues to the mortgage confirmation once the next view arrives.
  - The mortgage confirmation is `mortgageDlg`: "Mortgage Strasburg for $60? Paying it off later costs $66." Confirm sends `mortgage`.
  - Tapping a shaded (mortgaged) property: "Pay off Strasburg for $66?" Confirm sends `payOff`. Shaded properties light up only when they're in `payOffable`.
- **Build:**
  - Only `legal.buildable` lights up. Each tap adds a pending house, drawn faded.
  - After each tap, the client works out the next buildable streets itself. It applies the even rule over the deeds plus the pending houses, the bank supply minus pending, and `yourCash` minus the pending cost, using a pure function `nextBuildable(deeds, pending, group members, houseCost, cash, bankHouses, bankHotels)` in `screens.js`. The server re-checks everything when the batch arrives.
  - The 5th level on a street is a hotel.
  - **Undo** removes the last pending house.
  - The confirm button reads "Build 3 houses for $450"; then `buildConfirmDlg` shows the total and "Cash after building: $1,050", and confirm sends `build` with the batch.
  - When nothing more can be built because the bank is out, the screen shows "The bank is out of houses."
- **Sell** (used from the rent box and the Mortgage screen): `legal.sellable` lights up; each tap asks "Sell 1 house on Strasburg for $25?" and sends `sellBuilding`.

- [ ] **Step 1: Write the failing test.** Add `screensScriptServed` to `PagesTest`: `/js/screens.js` returns 200 and exports `nextBuildable`.
- [ ] **Step 2: Run it.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the test.** Expected: PASS. By hand: build 3 houses evenly on a full group and see "Build 3 houses for $450"; try an uneven tap and see that street not lit; mortgage a street in a built group through the "Sell all" path; pay off a mortgage; and use the rent box's Sell buildings to raise cash, after which Pay lights up.
- [ ] **Step 5: Commit.** `git commit -m "feat(web): Mortgage, Build and selling screens"`

---

### Task 11: Trade screens

**Files:**
- Modify: `js/screens.js`, `game.xhtml` (dialogs `tradeDlg`, `offerDlg`), `js/ll-client.js`

**Interfaces:**
- Consumes: `legal.canTrade`, `legal.tradePartners`, `legal.tradeableSpaces`, `legal.canAnswerTrade`, `legal.canAcceptTrade`, `view.trade`, and the players' jail cards.
- Produces: `Screens.open('trade')`.

Behavior (spec §5.4, §4.3):
- Tapping **Trade** dims the board and brightens the names of the players in `tradePartners`. Tapping one opens `tradeDlg`.
- `tradeDlg` shows **both players' boxes side by side**: property icons (color band, short name, house marks, mortgage shading, key icon for jail cards). Icons not in `tradeableSpaces` are greyed and can't be tapped.
- Tapping an icon toggles it into the offer, and each side has a cash field. The trader's own cash field is capped at their cash; the partner's field has no cap shown.
- **Offer** sends `proposeTrade` with the terms.
- While the trade is open, everyone else's status line reads "Dean and Sam are trading."
- The partner (or the trader, after a counter) gets `offerDlg` with the offer in words ("Dean offers Strasburg and $200 for your Lititz.") and a 30-second countdown:
  - **Accept** is enabled only when `legal.canAcceptTrade` is true, with no reason given.
  - **Decline** sends `declineTrade`.
  - **Counter** reopens `tradeDlg`, pre-filled with the current terms, and sends `counterTrade`.

  The terms are always written from the original trader's side; `screens.js` flips them for display.
- After a completed trade, a newly received mortgaged property brings up `decisionDlg` (Task 8).

- [ ] **Step 1: Write the failing test.** `PagesTest.gamePageHasTradeDialogs`: the body has `widgetVar="tradeDlg"` and `widgetVar="offerDlg"`.
- [ ] **Step 2: Run it.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the test.** Expected: PASS. By hand, with three windows:
  - p1 offers Strasburg plus $50 for p2's Lititz; p2 counters with $100; p1 accepts; all three windows show "Dean traded Strasburg and $100 to Sam for Lititz."
  - ask p2 for more cash than they have, and p2's Accept is disabled while p1's window shows nothing about it
  - let an offer run 30 s, and it shows as expired
  - a property in a built group can't be tapped
- [ ] **Step 5: Commit.** `git commit -m "feat(web): trade screens with counters"`

---

### Task 12: Host settings, end of game and spectators

**Files:**
- Modify: `game.xhtml` (gear button `ll-settings`, `settingsMenu`, confirmation dialogs), `js/ll-client.js`, `web/LobbyBean.java` (nothing new if the lobby's remove already works)
- Test: `src/test/java/com/landlord/live/GameSocketTest.java` (add cases)

**Interfaces:**
- Consumes: `legal.isHost`, `legal.canSkipTurn`, `legal.removable`, `legal.canEndGame`, and `view.results`.
- Produces: the gear button, visible only when `view.youAreHost`, opening a `p:menu` with:
  - **End game:** confirm "End the game now and show everyone's totals?", then send `endGame`.
  - **Skip turn:** confirm "Skip Dean's turn? It won't count as a forfeit.", then send `skipTurn`.
  - **Remove player:** a list of `removable` players, then confirm "Remove Sam from the game?", then send `removePlayer`.

Also:
- **Final results** (spec §7.1): `resultsDlg` lists every result in order, with the liquidation value, for an early end. When one player is left standing, it says "Sam wins!" and lists the others.
- **Spectators** (spec §7.4): a bankrupt player keeps the board and the player boxes, but has no action bar, and sees "You're watching." A **Leave** link goes back to `/index.xhtml`.
- **Removed:** `removedDlg` (Task 8), and the seat cookie is cleared on the next page load.
- **Host change:** after a `HostChanged` notice, the gear appears on the new host's phone.

- [ ] **Step 1: Write the failing tests.**
  - `hostEndsGameEveryoneGetsResults`: the host sends `endGame`; every phone's `view.results` is set, the phase is `GAME_OVER`, and these are the only messages with any cash other than the receiver's own.
  - `nonHostSettingsRejected`: p2's `skipTurn` gives `rejected` "only the host can do that".
  - `hostRemovedByForfeitsPassesGear`: after the host is removed by two forfeits (advance the clock and call `Ticker.tickAll()`), p2's `view.youAreHost` is true.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS. Then run `.\mvnw.cmd verify`.

  By hand, play a full 3-player game over Wi-Fi on real phones (spec milestone 5), until one player goes bankrupt and the host ends the game. Write down anything that felt wrong in `docs/playtest-notes.md`, and fix what's clearly a bug before committing.
- [ ] **Step 5: Commit.** `git commit -m "feat(web): host settings, results and spectators"`

---

## Self-Review Notes

- **Spec coverage:**
  - §4.1: Tasks 2 and 7
  - §4.2: Tasks 8 and 9
  - §4.3: Tasks 9 and 11
  - §4.4: Tasks 3, 6 and 11
  - §4.5: Tasks 5 and 12
  - §4.6: Tasks 1 and 9
  - §5.1–§5.3: Tasks 8 and 9
  - §5.4: Task 11
  - §5.5–§5.6: Task 10
  - §5.7: Tasks 5 and 6 (Touch, ticker)
  - §6.2: Tasks 3 and 8
  - §6.5: Task 8
  - §6.8, the OK box: Task 8
  - §7: Task 12
  - §8: Task 4
  - §9.4–§9.5: Tasks 3, 5, 6 and 7
  - §9.8: Task 2
  - §10: Tasks 6 and 9
- **Left to Plan 3:** the Playwright end-to-end tests (spec §11, last row), the container image and deploying to the free host, and the separate Playwright CI job.
