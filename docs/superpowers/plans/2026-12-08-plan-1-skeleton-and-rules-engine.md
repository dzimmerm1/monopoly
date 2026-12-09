# Lanco Landlords: Plan 1 of 3, Skeleton and Rules Engine

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Quarkus project that builds and runs in CI, with the full Lanco Landlords rules engine in plain Java, proven by JUnit tests and without any UI.

**Architecture:**
- One Maven project, base package `com.landlord`.
- `com.landlord.rules` holds the engine and uses only the JDK.
- `com.landlord.board` loads the board and card JSON with Jackson.
- The engine is a mutable `Game` aggregate. Each player action goes through `Game.apply(playerId, command, now)`, and timeouts go through `Game.tick(now)`. Each call checks everything before changing anything, then returns the events it caused.
- Randomness comes in through `Dice` and `Shuffler`, and time comes in through `now`, so tests are deterministic.

**Tech Stack:**
- JDK 25 and Maven 3.10 (already installed at `C:\dev\tools`)
- Quarkus platform **3.40.2**, with `quarkus-primefaces` **4.16.4** (PrimeFaces 16 on MyFaces 4.1)
- `quarkus-websockets-next` and `quarkus-jackson`
- PrimeFlex **3.3.1** from the `org.webjars.npm:primeflex` webjar
- JUnit 5 and AssertJ 3.27.7

**Spec:** `docs/spec.md`. Every task implicitly includes the spec sections it names.

**The series:**
- Plan 1 (this one): skeleton and rules engine, spec milestones 1–3.
- Plan 2: session, WebSocket and PrimeFaces/PrimeFlex screens, milestones 4–5.
- Plan 3: Playwright end-to-end tests, container and deploy, milestones 6–7.

Plans 2 and 3 get written after this one is done, so they can use the real interfaces.

## Global Constraints

- **Versions:**
  - Java release **25** (`maven.compiler.release=25`).
  - Quarkus **3.40.2**. Don't use Quarkus 4.x: quarkus-primefaces 4.16.4 is built against 3.40.
  - Run the build through the Maven wrapper.
- **No outside dependencies in the rules:** `com.landlord.rules` imports nothing outside `java.*`. Task 1 adds an ArchUnit-free check for this as a plain test that scans the source files.
- **Game numbers:** starting cash **$1500**, **$200** for passing Start, jail fine **$50**, a bank of **32 houses and 12 hotels**, mortgage value **half the price**, paying off a mortgage costs the mortgage amount **+10%**, and buildings sell back at **half price**.
- **Timing:**
  - **5 seconds** of roll countdown when rent could be called.
  - **30 seconds** each for the turn timer, the rent or debt timer, and an answer to a trade.
  - **Two forfeits in a row** remove a player.
- **Rules the group chose:**
  - **No auctions** anywhere.
  - Owners **must call rent** before the next roll.
  - Trades only on the trader's **own turn**.
  - Automatic raising of cash sells **hotels, then houses, then mortgages**, each **cheapest first**.
  - A host skip **doesn't count** as a forfeit.
- **Privacy:** cash is private. Nothing in the engine's events may carry another player's balance. Only `GameOver` carries the liquidation totals.
- **Board content:**
  - Names are the Lancaster County board in spec §2.1 and the cards in §6.8, word for word.
  - Prices come from the formula in Task 2.
  - Don't use the original trademarked board's names, prices or card text.
- **Windows:** write commands in PowerShell form (`.\mvnw.cmd`). CI runs `./mvnw` on Linux.

## Review Focus

These five cases aren't covered by the spec's examples, and each one gets a test in the task named:

1. **Rent called after the lander has already ended their turn,** before the next player rolls. The debt still belongs to the lander, nobody can roll until it's settled, and the lander can sell and mortgage but not trade. (Task 7)
2. **A trade made stale by later actions.** The offered property gains buildings or changes owner, or someone's cash drops, before the answer. *Accept* must be refused or hidden, never half-applied. (Task 11)
3. **Two hotels broken when the bank has fewer than 4 houses.** The group is levelled down evenly, and the bank's counts never go negative. (Task 8)
4. **A player removed or going bankrupt while they're the creditor of an open debt, or a party to an open trade.** The debt is paid to the bank instead, and the trade is cancelled. (Task 13)
5. **A "pay each player" card when the payer can't afford it.** The full amount becomes a debt to the bank (spec §6.8), and other players never learn the payer's cash. (Task 10)

---

## File Structure

```
pom.xml, mvnw, mvnw.cmd, .mvn/wrapper/…        Task 1
.gitattributes, .github/workflows/ci.yml        Task 1
src/main/resources/application.properties       Task 1
src/main/resources/META-INF/resources/index.xhtml   Task 1 (placeholder page, PrimeFlex check)
src/main/resources/boards/lancaster.json         Task 2
src/main/resources/boards/lancaster-cards.json   Task 3
src/main/java/com/landlord/board/BoardLoader.java      Tasks 2–3
src/main/java/com/landlord/rules/
  Space.java SpaceType.java ColorGroup.java Board.java          Task 2
  Card.java CardAction.java DeckType.java                       Task 3
  Pawn.java PlayerId.java Player.java PlayerStatus.java         Task 4
  Deed.java Phase.java Dice.java Shuffler.java Rules.java       Task 4  (Rules = constants)
  Command.java Event.java Rejected.java Outcome.java            Task 4
  Game.java                     Tasks 4–13 (aggregate; grows each task)
  RentCalculator.java           Task 6
  Buildings.java                Task 8  (even-rule logic, pure functions)
  Liquidator.java               Task 12 (automatic raising of cash)
  TradeOffer.java               Task 11
  Debt.java RentWindow.java     Task 7
  LegalActions.java             Task 14
src/test/java/com/landlord/…    one test class per task, named below
```

`Game.java` will grow large. When it passes about 600 lines, move each area into a package-private helper that takes the `Game` (for example `TradeHandler`, `DebtHandler`). Don't change the public API when doing so.

## Core interfaces (defined in Task 4, used everywhere)

```java
// com.landlord.rules
public record PlayerId(String value) {}
public enum Pawn { DUCK, CAR, TOP_HAT, BATTLESHIP, DOG, WHEELBARROW, PENGUIN }
public enum PlayerStatus { ACTIVE, BANKRUPT, REMOVED }
public enum DeckType { MARKET_DAY, TOWN_HALL }
public enum Phase { AWAITING_ROLL, AWAITING_BUY, AWAITING_END, DEBT_DUE, TRADE_OPEN, MORTGAGE_DECISION, GAME_OVER }

public interface Dice { int roll(); }                 // 1..6; RandomDice and test ScriptedDice(int...)
public interface Shuffler { <T> List<T> shuffle(List<T> items); }   // RandomShuffler and test IdentityShuffler

public final class Player {  // mutable; only Game changes it
  PlayerId id(); String nickname(); Pawn pawn(); int cash(); int position();
  boolean inJail(); int jailTries(); List<DeckType> jailCards(); PlayerStatus status(); int consecutiveForfeits();
}
public record Deed(PlayerId owner, int buildings /*0–4 houses, 5 = hotel*/, boolean mortgaged, boolean payOffAtPar) {}

public record Outcome(List<Event> events) {}
public record Rejected(String reason) {}     // thrown as RejectedException(Rejected) by apply()

public final class Game {
  public static Game start(Board board, Map<DeckType, List<Card>> decks, List<NewPlayer> players,
                           PlayerId host, Dice dice, Shuffler shuffler, Instant now);
  public record NewPlayer(PlayerId id, String nickname, Pawn pawn) {}
  public Outcome apply(PlayerId actor, Command command, Instant now);   // throws RejectedException
  public Outcome tick(Instant now);                                     // timeouts only
  public LegalActions legalActions(PlayerId player, Instant now);       // Task 14
  // read-only accessors for tests and Plan 2 views:
  public Phase phase(); public Player current(); public Player player(PlayerId id); public List<Player> players();
  public Optional<Deed> deed(int spaceIndex); public int bankHouses(); public int bankHotels();
  public Optional<RentWindow> rentWindow(); public Optional<Debt> debt(); public Optional<TradeOffer> trade();
  public Instant turnDeadline(); public Optional<Instant> rollAllowedAt(); public PlayerId host();
  public int[] lastRoll(); public Board board();
}
```

`Command` is a sealed interface of records. Each task adds the ones it needs. The full set by the end:
- `Roll`, `Buy`, `Pass`, `EndTurn`
- `CallRent`, `PayDebt`
- `Build(Map<Integer,Integer> housesBySpace)`, `SellBuilding(int space)`, `SellGroup(ColorGroup g)`
- `Mortgage(int space)`, `PayOffMortgage(int space)`, `DecideTransferredMortgage(int space, boolean payOffNow)`
- `PayJailFine`, `UseJailCard`
- `ProposeTrade(TradeOffer.Terms t)`, `AcceptTrade`, `DeclineTrade`, `CounterTrade(TradeOffer.Terms t)`
- host only: `EndGameEarly`, `SkipTurn`, `RemovePlayer(PlayerId p)`

`Event` is a sealed interface of records. Each task adds the ones it needs, and every event carries the `PlayerId`s involved. **None carries a balance**, except `GameOver(List<Result> results)` where `Result(PlayerId, int liquidationValue)`.

**Note:** spec §9.2 describes an immutable `GameState` with `Engine.apply(state, …)`. This plan uses a mutable `Game` that is guarded by the per-game lock instead, because it's simpler in Java and behaves the same way. Task 4 updates spec §9.2 to match.

---

### Task 1: Project skeleton, placeholder page and CI

**Files:**
- Create: `pom.xml`, Maven wrapper, `.gitattributes`, `.github/workflows/ci.yml`, `src/main/resources/application.properties`, `src/main/resources/META-INF/resources/index.xhtml`
- Test: `src/test/java/com/landlord/SkeletonTest.java`, `src/test/java/com/landlord/RulesPurityTest.java`

**Interfaces:** Produces the build that every later task uses: `.\mvnw.cmd test` and `.\mvnw.cmd verify`.

- [ ] **Step 1: Generate the project.** Run `mvn io.quarkus.platform:quarkus-maven-plugin:3.40.2:create -DprojectGroupId=com.landlord -DprojectArtifactId=lanco-landlords -DjavaVersion=25 -Dextensions="websockets-next,jackson"`. Move the generated files into the repo root and delete the generated sample classes.
- [ ] **Step 2: Edit `pom.xml`.**
  - Set `maven.compiler.release` to `25`.
  - Add `io.quarkiverse.primefaces:quarkus-primefaces:4.16.4`, `org.webjars.npm:primeflex:3.3.1`, and the test-scoped `org.assertj:assertj-core:3.27.7`, `io.quarkus:quarkus-junit5` and `io.rest-assured:rest-assured`.
- [ ] **Step 3: Add `index.xhtml`.** A JSF page with the title "Lanco Landlords" that links `/webjars/primeflex/3.3.1/primeflex.min.css`. It contains a `<div class="flex justify-content-center p-4">` holding a `p:outputLabel` with the text "Lanco Landlords". In `application.properties`, set `quarkus.myfaces.project-stage=Development` and leave `quarkus.http.host` unset. Set the PrimeFaces theme to `saga` (spec §4.6) through the `primefaces.THEME` context parameter, in `src/main/webapp/WEB-INF/web.xml`, or wherever the quarkus-primefaces docs say. The dark-mode switch to Arya and the Lancaster accent colors are Plan 2's job.
- [ ] **Step 4: Write the failing tests.**

```java
@QuarkusTest class SkeletonTest {
  @Test void homePageRendersWithPrimeFlex() {
    given().get("/index.xhtml").then().statusCode(200)
      .body(containsString("Lanco Landlords"), containsString("primeflex.min.css"));
  }
  @Test void primeFlexCssIsServed() { given().get("/webjars/primeflex/3.3.1/primeflex.min.css").then().statusCode(200); }
}
class RulesPurityTest {   // scans src/main/java/com/landlord/rules/**/*.java
  @Test void rulesPackageImportsOnlyJdk() { /* every "import " line starts with "import java." or "import static java." */ }
}
```

- [ ] **Step 5: Run `.\mvnw.cmd test`.** Expected: PASS. (`RulesPurityTest` passes trivially until the package exists. Create `rules/package-info.java` so the folder is there.) If PrimeFaces fails to start on 3.40.2, check the quarkus-primefaces docs for the matching platform version and pin that instead. Record the change in the commit message.
- [ ] **Step 6: Add the CI and line-ending files.**
  - `.gitattributes`: `* text=auto` and `mvnw text eol=lf`.
  - `ci.yml`: on push and pull request, `ubuntu-latest`, `actions/setup-java@v4` with Temurin 25 and `cache: maven`, then `./mvnw -B verify`.
- [ ] **Step 7: Commit.** `git commit -m "build: Quarkus 3.40 skeleton with PrimeFaces, PrimeFlex, WebSockets Next and CI"`

### Task 2: Board model and Lancaster County board data

**Files:**
- Create: `rules/Space.java`, `SpaceType.java`, `ColorGroup.java`, `Board.java`, `board/BoardLoader.java`, `resources/boards/lancaster.json`
- Test: `src/test/java/com/landlord/board/BoardLoaderTest.java`

**Interfaces:**
- Produces:
  - `enum SpaceType { START, STREET, ROUTE, UTILITY, TAX, MARKET_DAY, TOWN_HALL, JAIL, FREE_PARKING, GO_TO_JAIL }`
  - `enum ColorGroup { BROWN, LIGHT_BLUE, PINK, ORANGE, RED, YELLOW, GREEN, DARK_BLUE }`, in board order
  - `record Space(int index, String name, SpaceType type, ColorGroup group, int price, List<Integer> rents, int houseCost, int tax)`. Here `group` is null when the space isn't a street, and the record has the method `int mortgageValue()` = `price / 2`.
  - `record Board(List<Space> spaces)` with:
    - `Space space(int i)`
    - `List<Space> group(ColorGroup g)`
    - `int jailIndex()` (10)
    - `int nextOfType(int from, SpaceType t)` (the next matching space going forward, wrapping around)
  - `BoardLoader.loadBoard(String classpathResource)`, which returns a `Board` and throws `IllegalStateException` with the reason if the checks fail.

**Board order** (index: name). Streets show their group, and every other space shows its type:

```
0 Start | 1 Gap BROWN | 2 Town Hall | 3 Christiana BROWN | 4 County Tax (tax 180) | 5 Route 30
6 Quarryville LIGHT_BLUE | 7 Market Day | 8 Willow Street LIGHT_BLUE | 9 Strasburg LIGHT_BLUE | 10 Jail
11 Bird-in-Hand PINK | 12 Susquehanna Electric | 13 Intercourse PINK | 14 Paradise PINK | 15 Route 222
16 Columbia ORANGE | 17 Town Hall | 18 Marietta ORANGE | 19 Washington Boro ORANGE | 20 Free Parking
21 Elizabethtown RED | 22 Market Day | 23 Mount Joy RED | 24 Manheim RED | 25 Route 283
26 Ephrata YELLOW | 27 Akron YELLOW | 28 Conestoga Water Works | 29 New Holland YELLOW | 30 Go To Jail
31 Millersville GREEN | 32 Mountville GREEN | 33 Town Hall | 34 Salunga GREEN | 35 PA Turnpike
36 Market Day | 37 Lititz DARK_BLUE | 38 School Tax (tax 90) | 39 Brickerville DARK_BLUE
```

**Prices** (our own values):

| Group | Street prices, in board order | House cost |
|---|---|---|
| Brown | 50, 60 | 40 |
| Light blue | 90, 90, 120 | 50 |
| Pink | 130, 130, 150 | 90 |
| Orange | 170, 170, 190 | 100 |
| Red | 210, 210, 230 | 140 |
| Yellow | 250, 250, 270 | 150 |
| Green | 290, 290, 310 | 190 |
| Dark blue | 340, 380 | 200 |

- **Routes:** price 180, rents `[20, 45, 90, 180]` for owning 1–4 routes.
- **Utilities:** price 140, with an empty `rents` list (the dice multipliers ×4 and ×10 live in `RentCalculator`).

**Street rents:** six values `[base, 1 house, 2, 3, 4, hotel]`, where:
- `base = round(price × 0.07)`, rounding a half up
- the house and hotel rents are `base × 5, ×15, ×40, ×52, ×64`, each rounded to the nearest 5, with a half rounding up

Put the computed numbers in the JSON. The loader doesn't calculate them.

- [ ] **Step 1: Write the failing tests** in `BoardLoaderTest`:
  - `loadsFortySpacesInOrder`: `board.spaces()` has size 40, and `space(i).index() == i` for every i.
  - `groupsHaveExpectedSizes`: BROWN and DARK_BLUE have 2 streets, the other six groups have 3.
  - `streetRentsFollowFormula`: Gap is `[4,20,60,160,210,255]`, Strasburg is `[8,40,120,320,415,510]`, and Brickerville is `[27,135,405,1080,1405,1730]`.
  - `namesMatchSpec`: `space(34).name()` is `"Salunga"`, `space(39).name()` is `"Brickerville"`, and `space(35).name()` is `"PA Turnpike"`.
  - `nextOfTypeWraps`: `nextOfType(36, ROUTE) == 5` and `nextOfType(7, UTILITY) == 12`.
  - `rejectsBadBoard`: loading `boards/test-bad.json` (a test resource with 39 spaces) throws `IllegalStateException` with a message containing `"40"`.
- [ ] **Step 2: Run `.\mvnw.cmd test -Dtest=BoardLoaderTest`.** Expected: FAIL (the classes don't exist yet).
- [ ] **Step 3: Implement the records, `Board`, `BoardLoader` and `lancaster.json`.** The loader checks:
  - there are 40 spaces, with indexes 0–39
  - each group has the size above
  - every street has 6 rents and a house cost greater than 0
  - every route has 4 rents
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): Lancaster County board model and data"`

### Task 3: Card model and the Market Day / Town Hall decks

**Files:**
- Create: `rules/Card.java`, `CardAction.java`, `DeckType.java`, `resources/boards/lancaster-cards.json`
- Modify: `board/BoardLoader.java`
- Test: `board/CardLoaderTest.java`

**Interfaces:**
- Produces:
  - `record Card(DeckType deck, int number, String text, CardAction action)`
  - `sealed interface CardAction`, with these records:
    - `MoveTo(int index)`
    - `MoveBy(int steps)`, where the steps are negative for "go back"
    - `MoveToNearest(SpaceType type)`
    - `Collect(int amount)` and `Pay(int amount)`
    - `PayEachPlayer(int amount)` and `CollectFromEachPlayer(int amount)`
    - `Repairs(int perHouse, int perHotel)`
    - `GoToJail()` and `JailFree()`
  - `BoardLoader.loadCards(String resource, Board board)`, which returns a `Map<DeckType, List<Card>>`.
- **JSON shape:** `{"deck":"MARKET_DAY","number":2,"text":"…","action":{"type":"MOVE_TO","target":"Lititz"}}`. Targets are space **names**, which the loader resolves to indexes.

- [ ] **Step 1: Write the failing tests.**
  - `sixteenCardsPerDeck`: both decks have 16 cards, numbered 1–16.
  - `cardTextMatchesSpec`: Market Day #8 text equals `"Stuck behind a horse and buggy on Route 30. Go back 3 spaces."` and has the action `MoveBy(-3)`. Town Hall #16 is `Repairs(40, 115)`.
  - `moveTargetsResolve`: Market Day #2 is `MoveTo(37)` (Lititz), and #16 is `MoveTo(15)` (Route 222).
  - `eachDeckHasOneJailAndOneJailFree`.
  - `unknownTargetRejected`: loading `boards/test-bad-cards.json` throws `IllegalStateException`, and the message names the unknown target.
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.** Copy all 32 card texts and actions from spec §6.8 word for word.
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): Market Day and Town Hall decks"`

### Task 4: Game start, rolling, moving, doubles and ending a turn

**Files:**
- Create: `Pawn`, `PlayerId`, `Player`, `PlayerStatus`, `Deed`, `Phase`, `Dice`, `Shuffler`, `Rules`, `Command`, `Event`, `Rejected`, `RejectedException`, `Outcome`, `Game`
- Create (test): `test/.../rules/ScriptedDice.java`, `IdentityShuffler.java`, `GameFixture.java`
- Modify: `docs/spec.md` §9.2, to describe the mutable `Game` (see the note under Core interfaces)
- Test: `rules/TurnTest.java`

**Interfaces:**
- Produces everything listed under "Core interfaces", plus:
  - `Rules`: the constants from Global Constraints, such as `START_CASH = 1500`, `PASS_START = 200`, `TURN_SECONDS = 30`, `ROLL_COUNTDOWN_SECONDS = 5` and `ANIMATION_ALLOWANCE_SECONDS = 3`.
  - Commands: `Roll` and `EndTurn`.
  - Events: `TurnStarted(PlayerId)`, `DiceRolled(PlayerId, int d1, int d2)`, `Moved(PlayerId, int from, int to, boolean passedStart)`, `WentToJail(PlayerId)`, `TurnEnded(PlayerId)`.
- `GameFixture.game(int players, int... dice)` builds a game with players `p1…pN` (p1 is the host), the real board and decks, `ScriptedDice` and `IdentityShuffler`, at a fixed `Instant T0`.
- **Test hooks:** `Game` gets package-private test hooks that later tasks use to set up situations: `testSetPosition(PlayerId, int)`, `testSetCash(PlayerId, int)`, `testSetBankHouses(int)` and `testGiveDeed(int space, PlayerId owner, int buildings, boolean mortgaged)`. The test classes live in package `com.landlord.rules`, so they can reach them.

**Behavior:**
- `start` sets everyone's cash to 1500 and position to 0. The players keep the order they're given (Plan 2 randomizes it). Each deck is shuffled once. The phase is `AWAITING_ROLL`, and `turnDeadline` = `now + 30s`.
- `Roll` is allowed only for the current player, in `AWAITING_ROLL`, and only when `now >= rollAllowedAt`. It moves the pawn and collects $200 when passing or landing on Start. Then:
  - a third double in a row goes to jail (`WentToJail`), and the phase becomes `AWAITING_END` with no roll again
  - otherwise the landing is resolved (later tasks fill this in), and the phase becomes `AWAITING_END`
  - after a double, `legalActions` (Task 14) offers *Roll again* instead of *End turn*, so `Roll` stays allowed in `AWAITING_END` while the doubles flag is set
- The turn deadline after each roll is `now + 3s + 30s`.
- `EndTurn` is refused while there's a pending double, or while a debt or trade is open. Otherwise it moves to the next `ACTIVE` player, resets the doubles count, sets the phase to `AWAITING_ROLL`, and emits `TurnEnded` and `TurnStarted`.
- Any accepted command from the current player resets `turnDeadline = now + 30s`, unless a later task pauses the timer.

- [ ] **Step 1: Write the failing tests** in `TurnTest`:
  - `startGivesEachPlayer1500AtStart`
  - `rollMovesByDiceTotal`: dice `3,4` move p1 to 7, with the events `DiceRolled(p1,3,4)` and `Moved(p1,0,7,false)`.
  - `passingStartPays200`: set p1's position to 38 through a package-private test hook `Game.testSetPosition`. Dice `1,2` land on 1, and p1's cash is 1700.
  - `doublesAllowRollAgainAndBlockEndTurn`: dice `2,2` give `phase() == AWAITING_END`. `EndTurn` is rejected, and a second `Roll` is accepted.
  - `threeDoublesGoToJail`: dice `1,1, 2,2, 3,3` put p1 at position 10 and `inJail()`. A following `Roll` is rejected.
  - `onlyCurrentPlayerMayRoll`: p2 rolling is rejected with a message containing `"not your turn"`.
  - `endTurnPassesToNextActivePlayer`
- [ ] **Step 2: Run `.\mvnw.cmd test -Dtest=TurnTest`.** Expected: FAIL.
- [ ] **Step 3: Implement the types and `Game` above, and update spec §9.2.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): game start, rolling, doubles and turns"`

### Task 5: Buying and passing (no auctions)

**Files:** Modify `Game.java`, `Command.java`, `Event.java`. Test: `rules/BuyTest.java`.

**Interfaces:**
- Produces:
  - Commands: `Buy` and `Pass`.
  - Events: `Bought(PlayerId, int space, int price)` and `Passed(PlayerId, int space)`.
  - Phase: `AWAITING_BUY`.

- [ ] **Step 1: Write the failing tests.**
  - `landingOnUnownedStreetAsksToBuy`: the phase is `AWAITING_BUY`.
  - `buyTransfersOwnershipAndCash`: landing on Strasburg (index 9) with dice `4,5` and buying gives `deed(9).owner() == p1` and cash 1380.
  - `cannotBuyWithoutCash`: with p1's cash set to 100 through the test hook, `Buy` on Strasburg is rejected with `"not enough cash"`.
  - `passLeavesItWithBankAndNoAuction`: after `Pass`, `deed(9)` is empty, the phase is `AWAITING_END`, and the events contain no auction event (none exists).
  - `routesAndUtilitiesCanBeBought`
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.** Resolving a landing on an unowned STREET, ROUTE or UTILITY sets the phase to `AWAITING_BUY`.
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): buy or pass, no auctions"`

### Task 6: Rent amounts

**Files:** Create `rules/RentCalculator.java`. Test: `rules/RentCalculatorTest.java`.

**Interfaces:**
- Produces `static int RentCalculator.rent(Board board, Map<Integer, Deed> deeds, int space, int diceTotal)`.

- [ ] **Step 1: Write the failing tests.**
  - `baseRent`: Gap owned with no buildings → 4.
  - `doubledForFullGroup`: Gap and Christiana with the same owner, unmortgaged → 8.
  - `notDoubledIfAnyInGroupMortgaged` → 4.
  - `housesUseTable`: Strasburg with 3 houses → 320, and with a hotel → 510.
  - `routesByCount`: one owner with 1 and with 3 routes → 20 and 90.
  - `utilities`: one utility with dice total 7 → 28, and both → 70.
  - `mortgagedPaysNothing` → 0.
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): rent calculation"`

### Task 7: Calling rent, the 5-second countdown and debts

**Files:** Create `rules/RentWindow.java` and `rules/Debt.java`. Modify `Game.java`. Test: `rules/CallRentTest.java`.

**Interfaces:**
- Produces:
  - `record RentWindow(PlayerId owner, PlayerId lander, int space, int diceTotal)`
  - `record Debt(PlayerId debtor, PlayerId creditor /*null = bank*/, int amount, String reason, Instant deadline)`
  - Commands: `CallRent` and `PayDebt`.
  - Events: `RentCalled(PlayerId owner, PlayerId lander, int space, int amount)` and `DebtPaid(PlayerId debtor, PlayerId creditor, int amount, boolean automatic, List<String> raisedBy)`.
  - Phase: `DEBT_DUE`.
  - `Game.chargeOrOwe(PlayerId debtor, PlayerId creditorOrNull, int amount, String reason, Instant now)`: pays at once if the debtor has the cash, otherwise opens a `Debt` with a deadline of `now + 30s`. Tasks 10 and 12 reuse it.

**Behavior:**
- **Opening the window:** landing on another active player's unmortgaged property opens a `RentWindow` and sets `rollAllowedAt = landedAt + 5s`. The lander gets no event about it; the owner's `legalActions` shows *Call rent* (Task 14).
- **Closing it:** the next accepted `Roll` by anyone closes the window, and the rent is lost.
- **Calling rent:** `CallRent` by the owner, while the window is open, creates a `Debt` with `deadline = now + 30s` for the rent amount, and sets the phase to `DEBT_DUE` (the previous phase is remembered).
- **While a debt is open:**
  - no one can `Roll` or `EndTurn`
  - the debtor may `PayDebt` (only if they have the cash), `SellBuilding`, `SellGroup` and `Mortgage`, even when it isn't their turn
  - each of those actions restarts the debt deadline
  - the current player's turn timer is paused, and resumes at `now + 30s` once the debt is settled
- **Paying:** `PayDebt` moves the cash and restores the previous phase.

- [ ] **Step 1: Write the failing tests.**
  - `windowOpensWithCountdown`: p2 owns Strasburg and p1 lands on it. `rentWindow()` is present, and `rollAllowedAt == landing + 5s`.
  - `rollBlockedDuringCountdown`: after p1 ends their turn, p2 rolling at `+4s` is rejected, and at `+5s` it's accepted.
  - `uncalledRentIsLostOnNextRoll`: after the next roll, `rentWindow()` is empty and p1's cash is unchanged.
  - `calledRentCreatesDebt`: p2 calls rent, giving `debt().amount() == 8` and the phase `DEBT_DUE`. p1 pays, so p1's cash drops by 8 and p2's rises by 8.
  - `noWindowOnMortgagedOrOwnProperty`
  - `rentCalledAfterLanderEndedTurn` (Review Focus 1): p1 lands and ends their turn. p2 calls rent before p3 rolls. The debt is p1's, p3's `Roll` is rejected, p1 can `Mortgage` but `ProposeTrade` is rejected (Task 11 adds the command, so mark this assertion `@Disabled("Task 11")` until then), and `PayDebt` lets play resume.
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): call rent window, countdown and debts"`

### Task 8: Building and selling buildings

**Files:** Create `rules/Buildings.java`. Modify `Game.java`. Test: `rules/BuildingsTest.java`.

**Interfaces:**
- Produces:
  - Commands: `Build(Map<Integer,Integer>)`, `SellBuilding(int)` and `SellGroup(ColorGroup)`.
  - Events: `Built(PlayerId, ColorGroup, int houses, int hotels, int cost)` and `BuildingsSold(PlayerId, ColorGroup, int houses, int hotels, int refund)`.
  - `Buildings.canBuildOn(Game g, PlayerId p, int space)`, `Buildings.canSellFrom(...)` and `Buildings.sellableSpaces(...)` (Tasks 12 and 14 use them).

**Behavior:**
- **When building is allowed:** only on the player's own turn, in `AWAITING_ROLL` or `AWAITING_END`, when they hold the full group with no mortgages.
- **Applying a build batch:** one house at a time, in ascending space order, and each step must pass the even rule (no street more than 1 above another). The 5th step on a street is a hotel: it needs every street in the group at 4 or more, takes 1 hotel from the bank and returns 4 houses. If the whole batch can't be afforded or supplied, it's rejected and nothing changes.
- **Selling:** at half the building cost, respecting the even rule.
- **Breaking a hotel:** it needs 4 houses from the bank. If the bank has fewer than 4, every building in that group is sold down evenly, as high as the bank's houses allow. The remainders go to the lowest space index first, so 5 houses for 3 streets gives `[2,2,1]`. Everything removed is refunded at half cost, counting a hotel as 5 × the house cost.
- **`SellGroup`:** sells every building in the group evenly, with one event.

- [ ] **Step 1: Write the failing tests.**
  - `buildEvenly`: with the full light-blue group, `Build({6:1,8:1,9:1})` leaves cash `1500 - 300 - 150` (that's buying 90+90+120 plus 3×50), sets `bankHouses() == 29`, and emits `Built(p1, LIGHT_BLUE, 3, 0, 150)`.
  - `unevenBuildRejected`: `Build({9:2})` on a bare group is rejected, and nothing changes.
  - `hotelSwapsFourHouses`: building to 4/4/4 and then +1 on 9 leaves 9 with 5 buildings, `bankHotels() == 11`, and the bank houses back up by 4.
  - `cannotBuildWithMortgageInGroup`
  - `sellMustBeEven`: at 3/3/2, selling from 8 is allowed. At 3/2/2, selling from 8 is rejected.
  - `sellRefundsHalf`
  - `bankOutOfHouses`: with `bankHouses` set to 0 through the test hook, building is rejected with `"bank is out of houses"`.
  - `hotelBreakWithShortSupply` (Review Focus 3): orange at 5/5/5 and `bankHouses = 5`. `SellBuilding(16)` leaves `[2,2,1]` (Columbia, Marietta, Washington Boro), `bankHouses == 0`, `bankHotels` up by 3, and the refund equals `(15 - 5) × 100 / 2` = 500.
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): even building, selling and bank supply"`

### Task 9: Mortgages and the 10% transfer rule

**Files:** Modify `Game.java`. Test: `rules/MortgageTest.java`.

**Interfaces:**
- Produces:
  - Commands: `Mortgage(int)`, `PayOffMortgage(int)` and `DecideTransferredMortgage(int, boolean)`.
  - Events: `Mortgaged(PlayerId, int space, int amount)`, `MortgagePaidOff(PlayerId, int space, int cost)` and `MortgageTransferFee(PlayerId, int space, int fee)`.
  - Phase: `MORTGAGE_DECISION`.
  - `Game.transferDeed(int space, PlayerId to, Instant now)` (Tasks 11 and 12 use it).

**Behavior:**
- **Mortgaging:** needs no buildings in the group, and pays `price / 2`.
- **Paying off:** costs `mortgage + 10%`, rounded up to the dollar. When `payOffAtPar` is set, it costs only the mortgage amount.
- **`transferDeed` of a mortgaged deed:**
  - the new owner pays a fee of 10% of the mortgage value (rounded up), through `chargeOrOwe` to the bank
  - the deed is marked `payOffAtPar`, and the phase becomes `MORTGAGE_DECISION` for the new owner, with a 30-second deadline
  - `DecideTransferredMortgage(space, true)` pays off at par
  - `false`, or the deadline passing (in `tick`), clears `payOffAtPar`
  - when no decisions are left, the previous phase comes back

- [ ] **Step 1: Write the failing tests.**
  - `mortgagePaysHalf`: Strasburg mortgaged gives +60.
  - `cannotMortgageWithBuildingsInGroup`
  - `payOffCostsPlusTenPercent`: Strasburg costs 66.
  - `transferredMortgageChargesFee`: `transferDeed(9, p2)` takes 6 from p2, and the phase is `MORTGAGE_DECISION`.
  - `payOffNowAtPar`: `DecideTransferredMortgage(9, true)` costs 60.
  - `keepThenLaterCostsPlusTen`: deciding `false`, then `PayOffMortgage(9)`, costs 66.
  - `decisionTimesOutToKeep`: a tick at `+31s` clears `payOffAtPar`.
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): mortgages and transferred-mortgage fee"`

### Task 10: Cards, taxes and jail

**Files:** Modify `Game.java`. Test: `rules/CardsTaxJailTest.java`.

**Interfaces:**
- Produces:
  - Commands: `PayJailFine` and `UseJailCard`.
  - Events: `CardDrawn(PlayerId, DeckType, int number, String text)`, `TaxPaid(PlayerId, int amount)`, `LeftJail(PlayerId, String how)` and `JailCardUsed(PlayerId, DeckType)`.

**Behavior** (spec §6.6 and §6.8):
- **Drawing:** the top card is drawn and goes to the bottom of its deck. A `JailFree` card is taken out of the deck and given to the player; when used or lost, it goes back to the bottom of its own deck.
- **Moving cards:** `MoveTo` and `MoveToNearest` go forward and collect $200 for passing Start. `MoveBy(-3)` doesn't. The new space resolves normally, including opening a rent window, buying, another card, or a tax.
- **Payments:**
  - `Pay` and `Repairs` go through `chargeOrOwe` to the bank.
  - `PayEachPlayer(n)`: if the payer has `n × others` in cash, each other active player gets n. Otherwise the whole amount becomes one `Debt` to the **bank** (spec §6.8). Once it's paid, the bank pays out n to each other player.
  - `CollectFromEachPlayer(n)`: each other player is charged through `chargeOrOwe`, with the drawer as creditor.
- **Taxes:** through `chargeOrOwe` to the bank.
- **Jail:**
  - `PayJailFine` ($50) and `UseJailCard` are allowed only before rolling.
  - Rolling doubles while in jail leaves jail and moves the pawn, with no roll again.
  - After the 3rd failed roll, the player pays $50 through `chargeOrOwe` and moves by that roll.
  - *Go To Jail* (space 30) and `GoToJail` cards never pay for passing Start, and going to jail by either route drops any pending double, so there's no roll again (spec §5.3).

- [ ] **Step 1: Write the failing tests.** Use `IdentityShuffler`, so the decks come out in JSON order.
  - `marketDayAdvanceToStart` (card #1): cash +200, position 0.
  - `goBackThree` (#8): from 7 to 4, and County Tax charges 180.
  - `nearestRoute` (#6): from 7 to 15, then a rent window opens if p2 owns 15.
  - `advancePastStartPays` (#3 from 36): reaches 26 with +200.
  - `jailFreeKeptAndReturned`: drawn, kept, then used, and it ends up at the bottom of the deck.
  - `repairsCharge`: 2 houses and 1 hotel under Town Hall #16 → 2×40 + 115 = 195.
  - `payEachPlayerUnaffordableOwesBank` (Review Focus 5): 4 players, the payer has $30, and Market Day #14 ($25 each = 75) gives `debt().creditor() == null` and `amount == 75`. No event includes the payer's cash. After it's paid, each other player has +25.
  - `jailThreeFailedRollsPays50AndMoves`
  - `jailDoublesLeaveWithoutRollAgain`
  - `goToJailSpaceNoPassStart`
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): card actions, taxes and jail"`

### Task 11: Trades with counters

**Files:** Create `rules/TradeOffer.java`. Modify `Game.java`. Test: `rules/TradeTest.java`.

**Interfaces:**
- Produces:
  - `record TradeOffer(PlayerId trader, PlayerId partner, Terms terms, PlayerId awaiting, Instant deadline)`
  - `record Terms(Set<Integer> giveSpaces, Set<Integer> getSpaces, int giveCash, int getCash, List<DeckType> giveJailCards, List<DeckType> getJailCards)`, seen from the **trader's** side
  - Commands: `ProposeTrade(Terms)`, `AcceptTrade`, `DeclineTrade` and `CounterTrade(Terms)`.
  - Events: `TradeOpened(PlayerId trader, PlayerId partner)`, `TradeCountered(PlayerId by)`, `TradeDeclined(PlayerId by, boolean timedOut)`, and `TradeCompleted(PlayerId trader, PlayerId partner, Terms terms)`, which carries the cash amounts (spec §5.4: the final deal is public).
  - Phase: `TRADE_OPEN`.
  - `Game.canAcceptTrade(PlayerId)`, used by Task 14.

**Behavior:**
- **Who can propose:** only the current player, in `AWAITING_ROLL`, `AWAITING_END`, or `DEBT_DUE` when they're the debtor.
- **What can be offered:** spaces must belong to the right side and have no buildings anywhere in their group. A player can't offer more cash than they have.
- **Answering:** the `awaiting` player has 30 seconds to Accept, Decline or Counter. A counter swaps `awaiting` and resets the deadline, while the trader stays the trader and the terms are still stored from the trader's side. A tick after the deadline declines it.
- **Turn timer:** the current player's turn timer is paused while a trade is open, and resumes at `now + 30s`.
- **Accepting:** everything is checked again at the moment of acceptance: ownership, no buildings, both sides' cash, and the accepter's cash covering any 10% mortgage fees they'd owe. If any check fails, the accept is rejected and nothing changes. Once accepted, the deeds move through `transferDeed`.
- **Privacy:** the rejection reason for a cash shortfall goes only to the accepter, and `legalActions` for the trader never shows it.

- [ ] **Step 1: Write the failing tests.**
  - `onlyCurrentPlayerMayPropose`
  - `acceptSwapsPropertyAndCash`: Strasburg plus $50 for Lititz. Afterwards the owners have swapped, the cash has moved, and there's a `TradeCompleted` event.
  - `counterGoesBackToTrader`: after a counter, `awaiting == trader`.
  - `unansweredOfferAutoDeclines`: a tick at `+31s` gives `TradeDeclined(partner, true)`, and the phase returns to where it was.
  - `cannotOfferPropertyInBuiltGroup`
  - `staleTradeRejectedAtomically` (Review Focus 2): between the offer and the answer, the partner's cash drops below `getCash` (through the test hook). `AcceptTrade` is rejected, and the ownership and cash are unchanged.
  - `jailCardTradable`
  - Turn on the `@Disabled` assertion in `CallRentTest.rentCalledAfterLanderEndedTurn`.
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): trades with counters and timeouts"`

### Task 12: Automatic payment and bankruptcy

**Files:** Create `rules/Liquidator.java`. Modify `Game.java`. Test: `rules/AutoPayBankruptcyTest.java`.

**Interfaces:**
- Produces:
  - `Liquidator.raise(Game g, PlayerId p, int needed)`, which returns a `List<String>` of human-readable steps such as `"sold 1 house on Strasburg"` and `"mortgaged Gap"`.
  - Event: `Bankrupt(PlayerId debtor, PlayerId creditorOrNull)`.

**Behavior:**
- **When it runs:** in `tick`, a `Debt` past its deadline calls `Liquidator.raise` for the shortfall, and then pays. The `DebtPaid` event has `automatic=true` and includes the `raisedBy` list.
- **The order** (spec §6.7):
  1. Hotels: in groups sorted by house cost ascending, then by space index.
  2. Houses: one at a time, by `Buildings.sellableSpaces`, cheapest group first.
  3. Mortgages: unmortgaged deeds in groups with no buildings, by price ascending and then by index.
  - It stops as soon as there's enough cash.
- **If it's still short:** the player goes bankrupt.
  - **To a player:** buildings are sold to the bank at half price, all cash goes to the creditor, the deeds go to the creditor through `transferDeed` (so mortgaged ones charge the fee), and jail cards go to the creditor.
  - **To the bank:** buildings go back to the bank's supply, deeds are removed (unowned and unmortgaged), and jail cards go to the bottom of their decks.
  - In both cases the status becomes `BANKRUPT`.
- **The game after a bankruptcy:**
  - if it was the bankrupt player's turn, the turn passes to the next active player
  - a creditor who isn't active any more is treated as the bank
  - if only one active player is left, the game ends with `GameOver`

- [ ] **Step 1: Write the failing tests.**
  - `autoPayFromCashAfter30s`: rent is called, and a tick at `+31s` pays it with `automatic=true` and an empty `raisedBy`.
  - `autoRaiseOrderHotelsHousesThenMortgages`: p1 owns light blue at 5/5/5 plus Gap, and has $0. A debt of $100 is paid by selling hotels on light blue first. Check that `raisedBy` starts with a hotel sale and contains no mortgage.
  - `cheapestFirst`: owning brown and dark blue, both mortgageable, Gap is mortgaged before Lititz.
  - `bankruptToPlayer`: the creditor receives the cash, the deeds and the jail card, and the fee is charged on mortgaged deeds.
  - `bankruptToBankReturnsPropertiesUnowned`: the deeds are empty, `bankHouses` is restored, and there's no auction.
  - `lastPlayerStandingWins`: `GameOver` with the winner first.
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): automatic payment and bankruptcy"`

### Task 13: Turn timer, forfeits, removal and host actions

**Files:** Modify `Game.java`. Test: `rules/TimersHostTest.java`.

**Interfaces:**
- Produces:
  - Commands: `SkipTurn`, `RemovePlayer(PlayerId)` and `EndGameEarly`, all host only.
  - Events: `TurnForfeited(PlayerId)`, `TurnSkipped(PlayerId)`, `PlayerRemoved(PlayerId)`, `HostChanged(PlayerId)` and `GameOver(List<Result>)`.
  - `static int Game.liquidationValue(Game g, PlayerId p)`.

**Behavior:**
- **Forfeits:** in `tick`, when `now > turnDeadline` and no debt, trade or mortgage decision is open, the turn is forfeited:
  - a pending buy counts as a pass, and a pending double is dropped
  - a bank payment that's due is auto-paid as in Task 12
  - a player in jail stays there, and their try count is unchanged
  - `consecutiveForfeits` goes up by 1, and play moves to the next player
  - at 2 forfeits the player is removed
- **Resetting the count:** any accepted command by a player resets their `consecutiveForfeits` to 0.
- **`SkipTurn`:** does the same steps as a forfeit, but without counting one.
- **Removing a player:**
  - **Assets:** cash goes to the bank (it disappears), buildings go to the bank's supply, deeds are removed, and jail cards go to the bottom of their decks.
  - **Open business:** a trade involving them is cancelled, and a rent window where they're owner or lander is closed. A debt they owe is written off. A debt owed *to* them is redirected to the bank.
  - **Their turn:** if it was their turn, play moves on.
  - **Host:** if they were the host, the host role goes to the next active player in turn order (`HostChanged`).
  - The host can't remove themselves.
- **`EndGameEarly`:** ends the game with `GameOver`, listing every active player with their liquidation value, sorted highest first. The liquidation value is cash, plus half the cost of their buildings, plus the mortgage value of their unmortgaged deeds.

- [ ] **Step 1: Write the failing tests.**
  - `idle30sForfeitsTurn`: a tick at `+31s` gives `TurnForfeited(p1)`, and it's p2's turn.
  - `pendingBuyBecomesPass`
  - `twoForfeitsInARowRemove`: p1 forfeits twice in a row and is removed, and their deeds are gone. `PlayerRemoved(p1)`.
  - `actionResetsForfeitCount`: forfeit, then act on the next turn, then forfeit again, and p1 is still active.
  - `hostSkipDoesNotCount`: a skip, then a forfeit, and p2 is still active.
  - `removePlayerReturnsAssetsToBank`
  - `removedCreditorDebtGoesToBank` (Review Focus 4): p2 called rent on p1, and the host removes p2 before p1 pays. Now `debt().creditor() == null`, and an open trade with p2 is cancelled.
  - `hostCannotRemoveSelf`, `nonHostCannotSkip`
  - `hostRemovedByTimeoutPassesHost`
  - `endEarlyRanksByLiquidationValue`: p1 with $1000, a mortgaged Gap and 2 houses on light blue (all three owned) gets `1000 + 2×50/2 + 90/2×2 + 120/2` = 1200.
  - `timerPausedDuringDebtAndTrade`: with a debt open, a tick at `+31s` doesn't forfeit the turn.
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests.** Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): turn timer, forfeits, removal and host actions"`

### Task 14: Legal actions per player

**Files:** Create `rules/LegalActions.java`. Modify `Game.java`. Test: `rules/LegalActionsTest.java`.

**Interfaces:**
- Produces `record LegalActions(...)` with these fields:
  - `boolean canRoll`, `Optional<Instant> rollAllowedAt`, `boolean rollIsRollAgain`
  - `boolean canEndTurn`, `boolean canBuy`, `boolean buyAffordable`, `boolean canPass`
  - `boolean canCallRent`, `boolean canPayDebt`, `boolean canTrade`
  - `Set<PlayerId> tradePartners`, `Set<Integer> tradeableSpaces`, `boolean canAnswerTrade`, `boolean canAcceptTrade`
  - `Set<Integer> buildable`, `Set<Integer> sellable`, `Set<Integer> mortgageable`, `Set<Integer> payOffable`
  - `boolean canPayJailFine`, `boolean canUseJailCard`
  - `Set<Integer> pendingMortgageDecisions`
  - `boolean isHost`, `boolean canSkipTurn`, `Set<PlayerId> removable`, `boolean canEndGame`
  - `Instant turnDeadline` and `Optional<Instant> debtDeadline`, for the countdowns

  Plan 2 uses these to enable buttons and highlight properties.

- [ ] **Step 1: Write the failing tests.** Each case has a property test that every action reported legal is accepted by `apply`, and a sample of the illegal ones are rejected.
  - `rollAgainAfterDoubles`
  - `callRentOnlyForOwnerDuringWindow`
  - `buyNotAffordableShown`
  - `payOffOnlyWhenAffordable`
  - `buildableFollowsEvenRule`
  - `spectatorHasNoActions` (a BANKRUPT player)
  - `hostSeesSettings`
  - `canAcceptTradeFalseWhenShortButTraderNotTold`
- [ ] **Step 2: Run the tests.** Expected: FAIL.
- [ ] **Step 3: Implement `Game.legalActions(PlayerId, Instant)`.** Build it from the same checks that `apply` uses (factor out `canX` helpers rather than duplicating them).
- [ ] **Step 4: Run the full suite with `.\mvnw.cmd verify`.** Expected: BUILD SUCCESS, with every test passing.
- [ ] **Step 5: Commit.** `git commit -m "feat(rules): legal actions per player"`
