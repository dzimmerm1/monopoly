# Property Trading Board Game: Design Spec

**Status:** Draft for review. Nothing gets built until this is approved.
**Working title:** *Landlords* (placeholder, see §2)
**Date:** 2026-11-26
**Source:** The design conversation with Claude (claude.ai), where every decision about the game itself was made. Points that conversation left open are marked **[assumed]** and listed again in §15.

---

## 1. Summary

An online, turn-based property-trading board game for a group of friends, **each playing on their own phone** in the browser. Nobody installs anything. One player starts a game and privately shares a short **invite code**. Friends enter the code and a **nickname**, which is their name for the whole game.

A small **game server** acts as the referee. It holds the real game, enforces the rules and the timing, and sends each phone **only what that player is allowed to see**. In particular, each player sees only their own cash.

**Stack:** JDK 25 + Quarkus, PrimeFaces for forms and dialogs, Quarkus WebSockets Next for live updates, and a custom HTML/JavaScript board. The game is developed and tested locally, then moved to a free public host (e.g. Render).

## 2. Naming, theme and artwork

The game follows the traditional property-trading rules, but its **name, board space names, card text and artwork are our own**, not the trademarked originals. This keeps the option open to share the game beyond the group later.

- The repository folder can stay `monopoly`.
- Every board space, price, rent table and card lives in a data file (§9.6), so the theme can change without touching code. The examples in this spec use made-up names.

## 3. Goals and non-goals

**Goals (v1)**
- Every player on their own phone, in the browser, upright or sideways.
- Start a game, join with an invite code and a nickname. No accounts and no passwords.
- Traditional rules, with the group's house rules (§6): **no auctions**, and **owners must call rent**.
- Each player's cash is private (§4.4).
- The server is the referee: phones can't cheat or fall out of sync.
- A player who refreshes or briefly loses connection can rejoin their seat.
- The rules engine is fully covered by fast JUnit tests.
- Runs locally first, then on a free host from a container.

**Non-goals (v1)**
- The game sending texts or emails itself. The invite code is shared by hand.
- User accounts, matchmaking with strangers, computer players, chat.
- Saving games across server restarts (§9.8).

## 4. Screens and layout

### 4.1 Joining
1. **Start a game:** enter a nickname and tap *New game*. That player becomes the **host** and sees a short invite code, e.g. `K7PQX`, without look-alike characters such as 0/O and 1/I.
2. **Join:** enter the invite code and a nickname. Nicknames must be unique within a game.
3. **Lobby:** everyone sees who has joined. The host taps *Start* when everyone is in. **[assumed]** Turn order is random, and each player gets a distinct pawn color.

### 4.2 Game screen
- **Board:** square, filling the width of the screen. Players can **pinch to zoom**, because the spaces are small on a phone.
- **Player names:** a strip **across the top** when the phone is upright, a column **down the left** when it's sideways.
- **Whose turn:** the current player's name has a **colored outline** in the list, and a line under the board says "**Dean's turn**".
- **Your cash:** shown under the board. This is the only balance a player ever sees, apart from the final results (§7).
- **Action buttons:** shown only to the player whose turn it is (§5.1). The exception is *Call rent* (§6.2), which the owner sees even on someone else's turn. When the phone is upright the buttons sit under the board; when it's sideways they sit below the names.
- **Notices:** short public messages everyone sees, e.g. "Sam called rent. Dean paid $35." The notices are listed in §8.

### 4.3 Player box
Tapping any player's name opens a box showing:
- their **name**
- the **properties they own, as icons**: a small card with the color band and a short name. Transit stations get a train icon, utilities a bulb or tap. Houses and hotels are marked on the icon, and mortgaged properties are shaded.
- a **"Get out of jail free" card** if they hold one, shown as a **key icon**.

It **never shows another player's cash**. A player's own box may show their own cash.

### 4.4 Money privacy
- The server never sends a player's balance to anyone else's phone.
- When another player's cash matters (a trade, or rent they can't cover), the server checks it and only allows or blocks the action, without revealing the amount. See §5.2 and §6.2.
- All balances are revealed only on the final results screen when the host ends the game early (§7).

## 5. Turns

### 5.1 Turn options
On their turn a player has four buttons: **Trade, Mortgage, Build, Roll**.
- Before rolling, they can trade, mortgage and build as often as they like.
- After the roll and whatever the landing space calls for, *Roll* becomes ***End turn***. Trade, Mortgage and Build stay available.
- On **doubles**, the button reads ***Roll again*** instead (§5.3).

### 5.2 Rolling the dice
- Tapping *Roll* makes **two animated dice roll across the board**. Each shows a random value from 1 to 6, chosen by the server.
- The dice come to rest **side by side in the middle of the board**, with the **total in large numbers beneath them**:
  ```
     [ ⚃ ] [ ⚂ ]
         7
  ```
- On doubles, "**Doubles, roll again**" appears under the total.
- The dice and total **stay there until the next roll**, so anyone who glanced away can still see what happened.
- The pawn then **moves automatically**, one space at a time, to where it lands.

### 5.3 Doubles
- Doubles don't rush the turn. The pawn moves, and whatever the space calls for gets handled first (rent, buying, a card). Then the player gets the usual Trade, Mortgage and Build options. The next roll happens only when they tap ***Roll again***.
- A third doubles in a row sends the player to **jail**. Being sent to jail on any move ends the turn, with no further roll.

### 5.4 Trade
1. Tapping *Trade* **dims the board and brightens the other players' names**.
2. The trader taps the player they want to trade with.
3. **Both players' boxes appear side by side.** The trader taps property icons on **either side** to include them, and can add a **cash amount on each side**. "Get out of jail free" cards can be traded like properties.
4. **Cash limits:** a player can't offer more cash than they have. If the trader asks for more than the other player has, the game quietly blocks *Accept* on the other player's screen, without telling the trader why.
5. **Rule checks:** a property can't be traded while **any street in its color group has buildings**, so its icon shows **greyed out**. Mortgaged properties can be traded (§6.5).
6. The other player receives the offer with three choices: **Accept, Decline or Counter**. A counter lets them build their own offer, which goes back to the original trader. Offers can go back and forth **as many times as they like**, until someone accepts or declines.
7. While a trade is open, everyone else sees "**Dean and Sam are trading**", and the game waits.
8. When a trade is accepted, **everyone sees the final deal, including the cash**: "Dean traded Harbor Street and $200 to Sam for Summit Road."

### 5.5 Mortgage
Tapping *Mortgage* **dims the board so the player's own properties stand out**. **Mortgaged properties show in a different shade.** The Mortgage screen does three things:

1. **Mortgage a property:** the player taps a highlighted property (the first step), then confirms in a box that shows the amount they'll receive (half the printed price) and what it will cost to pay off (the second step). They receive the mortgage amount.
2. **Sell buildings first:** buildings can't be mortgaged. If the color group has any buildings, tapping the property first asks "**Sell all 5 houses on the blue group for $500?**". Confirming sells them all evenly (§6.4), then moves on to the mortgage confirmation.
3. **Pay off a mortgage:** tapping a shaded property costs the **mortgage amount + 10%**, with the same two-step confirmation. A shaded property is tappable only when the player has enough cash to pay it off.

**Mortgaged properties are shaded on everyone's board**, so others know no rent is due there.

### 5.6 Build
- A player can build only on a **complete color group with no mortgaged property in it**.
- Tapping *Build* dims the board and **highlights only the streets the player can build on right now**.
- **Each tap adds one house** to that street. **Pending houses show faded** until confirmed, and there's an **Undo** button.
- After each tap, only the streets allowed next under the **even-building rule** stay highlighted (§6.4). Streets stop lighting up once the player couldn't afford another house.
- **Hotels:** once every street in the group has 4 houses, the next tap on a street replaces its 4 houses with a hotel.
- **Confirming:** a button reads e.g. "**Build 3 houses for $450**". The box that follows shows the **total cost and the player's cash after building**.
- **Bank supply:** there are **32 houses and 12 hotels**. When the bank runs out, streets stop lighting up and the game shows "**The bank is out of houses.**"
- **On the board:** **house icons** sit on the street's color strip, and a **larger hotel icon** replaces them. Everyone can see them.
- Everyone sees a notice: "**Dean built 3 houses on the orange group.**"

## 6. Landing on spaces and money rules

### 6.1 Unowned property: buy or pass (no auctions)
- A box asks "**Buy Harbor Street for $240?**" with **Buy** and **Pass**.
- If the player can't afford it, Buy shows "**Not enough cash**" and only Pass works.
- After a pass, the property **stays with the bank** until someone else lands on it and buys it.
- **House rule: no auctions, anywhere in the game,** including bankruptcy (§7.3). This is the group's deliberate choice; don't add auctions back in.

### 6.2 Someone else's property: the owner must call rent
- **Rent isn't paid automatically.** When a pawn lands on another player's unmortgaged property, the **owner's screen shows a *Call rent* button** next to their usual options, even though it isn't their turn.
- **The player who landed gets no reminder.** Their screen just says where they landed, and spotting the rent is the owner's job.
- **Deadline:** the owner must call before **the next dice roll**, whether that's the lander's *Roll again* or the next player's roll. Otherwise the button disappears and **the rent is lost**.
- **5-second guarantee:** after a pawn lands on someone else's property, the next *Roll* or *Roll again* button shows a **5-second countdown** and can't be tapped until it finishes. The countdown appears **only when rent could actually be called**, so other turns aren't slowed down.
- **When called:** the lander sees "**Sam called rent. You owe $35 for Harbor Street**" with a **Pay** button. The amount is worked out by the server (§6.3). Everyone sees "**Sam called rent. Dean paid $35.**"
- **Mortgaged properties never show the button.**
- **Can't pay:** the rent box offers **Mortgage, Sell buildings and Trade** so the lander can raise the cash, and **Pay lights up once they have enough**. If there's no way to raise it, they go **bankrupt to the owner** (§7.2).
- **[assumed]** Once rent is called, the game waits until it's paid or the lander goes bankrupt. The lander can't roll or end their turn before then.

### 6.3 Rent amounts
- **Street with no buildings:** base rent, **doubled** when one owner holds the whole color group.
- **Street with houses or a hotel:** from the street's rent table.
- **Transit stations:** rent rises with how many stations the owner holds (1–4).
- **Utilities:** the dice total × 4 when the owner holds one, × 10 when they hold both.
- **Mortgaged property:** no rent.

### 6.4 Even building and selling
- No street in a color group can ever have **more than one house more** than another street in that group. This applies to building and to selling.
- **Selling some buildings** (e.g. to raise cash): only the streets the player is allowed to sell from are tappable. For example, with 3 houses on one street and 2 on the other, only the street with 3 lights up at first.
- **Selling everything in a group** (e.g. before mortgaging): one confirmation, and the game does the even selling in the background.
- Buildings sell back to the bank at **half what they cost**.
- **Selling a hotel** gives the player **4 houses** in its place, if the bank has 4. If it doesn't, the game automatically sells further down to as many houses as the bank can supply.

### 6.5 Mortgaged property changing hands (trade or bankruptcy)
- The new owner **pays the bank 10% of the mortgage amount right away** to take it.
- They may then **pay off the mortgage immediately for just the mortgage amount**.
- If they pay it off **later**, it costs the mortgage amount **plus 10%** again.
- **[assumed]** The game asks the new owner, property by property, "Pay off now / Keep mortgaged" right after the transfer.

### 6.6 Other spaces (standard rules)
These follow the traditional rules. The conversation didn't go into detail, so the specifics here are **[assumed]**:
- **Start:** collect $200 when passing or landing on it.
- **Card spaces:** two decks of 16 cards each (with our own text), shuffled at the start. A drawn card goes to the bottom of its deck. "Get out of jail free" cards stay with the player until used or traded, then return to the bottom of their deck.
- **Taxes:** pay the fixed amount to the bank.
- **Jail:** a player gets out by paying $50 before rolling, by using a card, or by rolling doubles (which moves them but doesn't give another roll). After 3 failed tries they must pay and then move by that roll. A player in jail can still call rent, trade and build. *Go To Jail*, a card, or three doubles send a player straight there, without collecting the $200 for Start.
- **Free Parking:** nothing happens.
- **Starting cash:** $1500 each.

## 7. Ending the game and bankruptcy

### 7.1 How the game ends
- **Normally:** the game continues until **everyone but one player is bankrupt**. That player wins.
- **Host ends early:** the host can end the game at any time. Each player's **liquidation value** is then:
  **cash + half the cost of their buildings + the mortgage value of their unmortgaged properties** (mortgaged properties add nothing).
  The **highest total wins**, and a **final results screen shows everyone's totals**. This is the only time private balances are shown.

### 7.2 Bankrupt to another player (can't pay their rent)
- Any buildings are sold to the bank at half price, and that cash goes to the creditor **along with all the bankrupt player's money**.
- The creditor gets **all the properties** and any **"Get out of jail free" cards**.
- Mortgaged properties follow §6.5.

### 7.3 Bankrupt to the bank (taxes, cards)
- Buildings go back to the bank's supply.
- "Get out of jail free" cards go back to the **bottom of their decks**.
- Properties become **unowned with their mortgages cleared**.
- **No auction** (house rule, replacing the original rule's auction). The properties stay with the bank until someone lands on them and buys them.

### 7.4 After going bankrupt
- A bankrupt player can **keep watching or leave**.
- Watchers can still tap players to see their properties, but have **no action buttons**.

## 8. Public notices
Everyone sees short messages for:
- Dice results and moves ("Dean rolled a 7")
- Buying a property ("Dean bought Harbor Street")
- Rent: "Sam called rent. Dean paid $35."
- Trades in progress ("Dean and Sam are trading") and accepted trades with full contents, including cash
- Building ("Dean built 3 houses on the orange group") and selling buildings
- Mortgaging and paying off mortgages
- Cards drawn, taxes paid, going to and getting out of jail
- Bankruptcies and the end of the game

These notices never mention anyone's remaining balance.

## 9. Architecture

```
 Phones (browser)                        Quarkus server (the referee)
┌────────────────────────┐   HTTP   ┌───────────────────────────────────┐
│ JSF/PrimeFaces pages    │◄───────►│ web     – JSF views and beans      │
│  (nickname, code,       │         │                                    │
│   lobby, dialogs)       │         │ live    – WebSockets Next          │
│ board.js (SVG board,    │ WebSock │           /ws/games/{code}         │
│  pawns, dice, houses)   │◄───────►│ session – games, seats, timers,    │
└────────────────────────┘         │           per-player views         │
                                   │ rules   – pure Java engine         │
                                   │           (no Quarkus imports)     │
                                   └───────────────────────────────────┘
```

### 9.1 Modules (Java packages in one Maven project)
| Package | What it does | Dependencies |
|---|---|---|
| `…rules` | Game state, commands, events, legality checks, rent, building and selling, mortgages, bankruptcy, liquidation value | JDK only |
| `…session` | Game registry (code → game), seats, host role, reconnect tokens, one lock per game, the rent and countdown timers, **per-player views** | `rules` |
| `…live` | WebSockets Next endpoint: receives commands, sends each player their own view and filtered events | `session`, Quarkus |
| `…web` | PrimeFaces views and backing beans for the nickname, invite code and lobby screens, plus dialog fragments | `session`, PrimeFaces |
| `…board` | Loads and checks the board and card data | `rules` |

`rules` must not import Quarkus, JSF or anything else outside the JDK.

### 9.2 Rules engine
- **`GameState`:** an immutable snapshot of the players, positions, cash, ownership, buildings, mortgages, decks, bank supply, the current phase, any rent that can still be called, and any open trade.
- **`Command`:** a sealed interface of player actions: `Roll`, `Buy`, `Pass`, `CallRent`, `PayRent`, `Build(batch)`, `SellBuildings`, `Mortgage`, `PayOffMortgage`, `ProposeTrade`, `AcceptTrade`, `DeclineTrade`, `CounterTrade`, `PayJailFine`, `UseJailCard`, `EndTurn`, `DeclareBankruptcy`, `EndGameEarly` (host only), and so on.
- **`Engine.apply(state, playerId, command, now)`** returns either a new state plus `Event`s, or `Rejected(reason)`.
- **Time is an input.** The 5-second countdown and the call-rent window use a passed-in clock, so tests can control time.
- **Randomness is injected** (a `Dice` interface and seeded deck shuffling), so tests can script exact rolls.
- **`legalActions(state, playerId)`** tells each phone which buttons to enable and which icons to highlight (buildable streets, sellable streets, mortgageable and payable properties, tradeable icons). The server checks every command again when it arrives.

### 9.3 Phases
`Lobby`, `AwaitingRoll`, `RollCountdown` (5 s), `AwaitingBuyDecision`, `RentDue` (called, waiting for payment), `RaisingFunds`, `TradeOpen` (the game waits), `AwaitingEndOrRollAgain`, `GameOver`. The **call-rent window** isn't a phase of its own: it runs alongside the other phases until the next roll.

### 9.4 Live updates and per-player views
- Each phone opens `/ws/games/{code}` and authenticates with its seat token.
- **From the client:** JSON commands.
- **From the server:** after every accepted command, the server sends **each player their own view**:
  - a snapshot with a version number: the board, positions, ownership, buildings and mortgages, everyone's properties and jail cards, and **only that player's own cash**
  - the events needed for the animations (dice, pawn moves, house icons)
  - that player's legal actions, including *Call rent* for the owner
- A rejected command gets a reply only to the player who sent it.
- Phones always redraw from the latest snapshot, so a phone that missed a message catches up on the next one.
- **Hidden checks:** "can they pay?" for trades and rent is decided by the server, and the other phone only sees whether *Accept* or *Pay* is enabled.

### 9.5 Identity and reconnecting
- Joining creates a random 128-bit **seat token**, stored in a cookie for that game.
- After a refresh or a dropped connection, the token reclaims the same seat and nickname.
- **[assumed]** A disconnected player shows as "away". The game waits for them on their turn, and the host can end the game early (§7.1) if someone never comes back.

### 9.6 Board and card data
- `src/main/resources/boards/<theme>.json` holds the 40 spaces, names, color groups, prices, rent tables, house costs and taxes.
- `src/main/resources/boards/<theme>-cards.json` holds both decks. Each card has text and an action (`MoveTo`, `MoveBy`, `Collect`, `Pay`, `PayEachPlayer`, `CollectFromEachPlayer`, `Repairs`, `GoToJail`, `JailFreeCard`, `MoveToNearest`).
- The text and names are our own (§2). The data is checked when the server starts.

### 9.7 Front end
- **PrimeFaces** for the nickname, invite code and lobby screens, and the dialog boxes: buy/pass, the two-step mortgage confirmations, selling buildings, the build cost confirmation, the trade offer (accept, decline, counter), rent due, and the final results.
- **`board.js`**, plain JavaScript drawing an SVG board:
  - pinch-to-zoom, and switching between the upright and sideways layouts
  - the dice rolling across the board and settling in the middle with the total
  - pawns moving one space at a time
  - house and hotel icons on the color strips, and shading for mortgaged properties
  - dimming and highlighting for Trade, Mortgage and Build
  - the player strip or column, the current-turn outline, the player boxes with property icons and the key icon
  - the 5-second countdown on the Roll button
- Tap targets are at least 44 px, which is why the board needs pinch-to-zoom.

### 9.8 Persistence
v1 keeps games **in memory**, and a restart ends games in progress. Finished or idle games are removed after **[assumed]** 6 hours. `GameState` is a plain value, so saving games to a database can be added later without changing the engine.

## 10. Non-functional requirements
- **Latency:** an action shows up on every phone within 1 second.
- **Cash privacy:** no message to a phone ever contains another player's balance. An automated test checks this (§11).
- **Security:**
  - the server checks every command, and no phone decides what's legal
  - tokens can't be guessed
  - host-only actions (Start, End game early) check the host's seat
  - **[assumed]** joining closes once the game starts
- **Browsers:** current Safari on iOS and Chrome on Android, plus desktop browsers for development.
- **Free hosting:** the server may sleep when idle, so the first person may wait about a minute for it to wake up. That's acceptable.

## 11. Testing
| Layer | Tool | What it covers |
|---|---|---|
| Rules | JUnit 5 + AssertJ | Every rule in §5–§7, using scripted dice and a controlled clock: rent in all its cases, the call-rent window and losing uncalled rent, the 5-second countdown, buy/pass with no auction, surrendered properties returning to the bank unowned and unmortgaged, even building and selling, hotels and the bank shortage, mortgaging and paying off, the 10% rule on transfers, doubles and three doubles, jail, trades with counters and greyed-out properties, both kinds of bankruptcy, liquidation value |
| Board data | JUnit | The bundled theme passes the data checks |
| Session/live | `@QuarkusTest` + WebSocket client | Create, join and start; per-player views; **no other player's cash in any message**; rejections go only to the sender; reconnecting; one lock per game |
| End to end | Playwright for Java | Several browser windows (one per player) play a short game with seeded dice, plus phone-sized upright and sideways viewports |

## 12. Development environment (Windows)
- **JDK 25 (Temurin):**
  ```powershell
  winget install EclipseAdoptium.Temurin.25.JDK
  ```
  Then confirm `java -version` reports 25 and that `JAVA_HOME` is set.
- **Quarkus CLI:** `scoop install quarkus-cli`. `choco install quarkus` or the JBang installer from quarkus.io also work. Use the generated Maven wrapper (`.\mvnw.cmd`).
- **Check versions:** confirm JDK 25 support in the release notes for the Quarkus version we pick, and choose a matching Quarkiverse `quarkus-primefaces` version.
- **Editor:** IntelliJ IDEA or VS Code with the Quarkus extension. Run `quarkus dev` for live reload.
- **Testing on real phones:**
  ```powershell
  quarkus dev "-Dquarkus.http.host=0.0.0.0"
  ```
  Find the laptop's IP with `ipconfig` and open `http://<ip>:8080` on phones on the same Wi-Fi. Allow the port through Windows Firewall (run in an admin PowerShell, once) and make sure the Wi-Fi network is set to *Private*:
  ```powershell
  New-NetFirewallRule -DisplayName "Quarkus dev 8080" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow -Profile Private
  ```
- **Several players on one computer:** a normal window, an InPrivate window and a second browser each count as a separate player.
- **Containers:** Podman Desktop (`winget install RedHat.Podman-Desktop`) or Docker Desktop. Test the image Quarkus generates locally before deploying it.
- **Line endings:** add a `.gitattributes` with `* text=auto` and `mvnw text eol=lf`.

## 13. CI/CD and hosting
- The GitHub repository is **private**.
- `.github/workflows/ci.yml`: on every push and pull request, use `ubuntu-latest` with Temurin 25 and run `./mvnw verify`. Playwright end-to-end tests run in a separate job.
- **Hosting:** a free host that runs containers and supports WebSockets (Render was suggested). Deploy from `main` once the game is playable.

## 14. Milestones
1. **Skeleton:** Quarkus project with PrimeFaces and WebSockets Next, `.gitattributes`, CI running green.
2. **Rules core:** board data, dice, movement, Start, buy/pass, call-rent with the countdown, rent amounts, taxes, jail, doubles.
3. **Rules complete:** build and sell with even rules and the bank supply, mortgages, trades with counters, cards, bankruptcy, ending early with liquidation values.
4. **Server:** create and join with invite codes, lobby, per-player views over WebSocket, reconnecting, cash-privacy test.
5. **Phone UI:** board, upright and sideways layouts, dice animation, pawns, player boxes and icons, the Trade, Mortgage and Build screens, the dialogs. Play-tested on real phones over Wi-Fi.
6. **End-to-end tests** with Playwright.
7. **Deploy** to the free host.

## 15. Open questions
1. **Theme and names:** which original theme for the board, title and cards?
2. **Number of players:** the minimum and maximum. **[assumed]** 2–6, so the upright name strip stays readable.
3. **Pawns:** colored pawns, or picked from a set of icons?
4. **Away players:** should the game wait forever for a disconnected player on their turn, or skip them after a time limit?
5. **Late joining:** can someone join a game already in progress? **[assumed]** No.
6. **Trades off-turn:** can a player start a trade only on their own turn, plus while raising cash? **[assumed]** Yes, that's all.
7. **Removing players:** can the host remove a player in the lobby or during the game?
8. **Java package name**, e.g. `com.<you>.landlords`.