# Lanco Landlords: Design Spec

**Status:** Draft for review. Nothing gets built until this is approved. This is a **demo** for a group of friends, not a product.
**Title:** *Lanco Landlords*
**Date:** 2026-11-26, updated 2026-12-08
**Source:** The design conversation with Claude (claude.ai), where every decision about the game itself was made. Points that conversation left open are marked **[assumed]** and listed again in §15.

---

## 1. Summary

An online, turn-based property-trading board game for a group of friends, **each playing on their own phone** in the browser. Nobody installs anything. One player starts a game and privately shares a short **invite code**. Friends enter the code and a **nickname**, which is their name for the whole game.

A small **game server** acts as the referee. It holds the real game, enforces the rules and the timing, and sends each phone **only what that player is allowed to see**. In particular, each player sees only their own cash.

**Stack:** JDK 25 + Quarkus, PrimeFaces for forms and dialogs, Quarkus WebSockets Next for live updates, and a custom HTML/JavaScript board. The game is developed and tested locally, then moved to a free public host (e.g. Render).

## 2. Naming, theme and artwork

The game follows the traditional property-trading rules and the classic board layout: 40 spaces, 8 color groups of 2–3 streets, 4 transit spaces, 2 utilities, 2 taxes and 6 card spaces. Its **name, space names, prices, card text and artwork are our own**, even for the demo, not the trademarked originals.

- The repository folder can stay `monopoly`.
- **Theme: towns of Lancaster County, PA.** Prices and rents are our own and rise around the board, from the first group to the last, as in the classic game.
- Every board space, price, rent table and card lives in a data file (§9.6), so the theme can change without touching code.

### 2.1 Lancaster County board
| Group (in board order) | Streets |
|---|---|
| 1. Brown (2) | Gap, Christiana |
| 2. Light blue (3) | Quarryville, Willow Street, Strasburg |
| 3. Pink (3) | Bird-in-Hand, Intercourse, Paradise |
| 4. Orange (3) | Columbia, Marietta, Washington Boro |
| 5. Red (3) | Elizabethtown, Mount Joy, Manheim |
| 6. Yellow (3) | Ephrata, Akron, New Holland |
| 7. Green (3) | Millersville, Mountville, Salunga |
| 8. Dark blue (2) | Lititz, Brickerville |

| Other spaces | Names |
|---|---|
| Transit (4, road-sign icon instead of a train) | Route 30, Route 222, Route 283, PA Turnpike |
| Utilities (2) | Conestoga Water Works, Susquehanna Electric |
| Taxes (2) | County Tax, School Tax |
| Card decks (3 spaces each) | *Market Day* and *Town Hall* (cards listed in §6.8) |
| Corners | Start, Jail / Just Visiting, Free Parking, Go To Jail |

**[assumed]** The utility names are made up and don't refer to real companies.

## 3. Goals and non-goals

**Goals (v1)**
- **2 to 6 players**, each on their own phone, in the browser, upright or sideways.
- Start a game, join with an invite code, a nickname and a pawn icon. No accounts and no passwords.
- Turns keep moving: a 60-second turn timer, automatic rent payment, and host settings (§5.7, §6.7, §4.5).
- Traditional rules, with the group's house rules (§6): **no auctions**, and **owners must call rent**.
- Each player's cash is private (§4.4).
- The server is the referee: phones can't cheat or fall out of sync.
- A player who refreshes or briefly loses connection can rejoin their seat.
- The rules engine is fully covered by fast JUnit tests.
- Runs locally first, then on a free host from a container.

**Non-goals (v1)**
- The game sending texts or emails itself. The invite code is shared by hand.
- User accounts, matchmaking with strangers, computer players, chat.
- Joining a game after it has started.
- Saving games across server restarts (§9.8).

## 4. Screens and layout

### 4.1 Joining
1. **Start a game:** enter a nickname, pick a pawn icon, and tap *New game*. That player becomes the **host** and sees a short invite code, e.g. `K7PQX`, without look-alike characters such as 0/O and 1/I.
2. **Join:** enter the invite code, a nickname and a pawn icon. Nicknames must be unique within a game.
3. **Pawn icons:** each player picks one of **Duck, Car, Top hat, Battleship, Dog, Wheelbarrow or Penguin**. Each icon can be taken by one player only, and icons already taken show greyed out. The icon is the player's pawn on the board, and it also appears next to their name in the player list and in their player box. The icon artwork is our own.
4. **Lobby:** everyone sees who has joined and their icons. The host taps *Start* when **2 to 6 players** are in. **[assumed]** Turn order is random. When the game starts everyone sees a notice with the order, e.g. "**Turn order: Sam, Dean, Lena. Sam goes first.**"
5. **No late joining:** the invite code stops working when the game starts, or once 6 players have joined.

### 4.2 Game screen
- **Board:** square, filling the width of the screen. Players can **pinch to zoom**, because the spaces are small on a phone.
- **Player names:** shown with each player's pawn icon, in a strip **across the top** when the phone is upright and a column **down the left** when it's sideways.
- **Timers:** when the turn timer or a rent timer is running, its countdown shows on the player's screen and next to their name for everyone (§5.7, §6.2).
- **Settings:** the host's screen also has a settings button (§4.5).
- **Whose turn:** the current player's name has a **colored outline** in the list, and a line under the board says "**Dean's turn**".
- **Your cash:** shown under the board. This is the only balance a player ever sees, apart from the final results (§7).
- **Action buttons:** shown only to the player whose turn it is (§5.1). The exception is *Call rent* (§6.2), which the owner sees even on someone else's turn. When the phone is upright the buttons sit under the board; when it's sideways they sit below the names.
- **Notices:** short public messages everyone sees, e.g. "Sam called rent. Dean paid $35." The notices are listed in §8.

### 4.3 Player box
The player strip starts with **your own box**, then the others in turn order, starting with whoever plays after you. Each player has a fixed pawn colour, used for their pawn on the board and their icon in the strip. Your own box always shows your cash, your properties and your jail cards. Tapping another player's box drops a panel open below it (one at a time; tapping again closes it) showing:
- their **name**
- the **properties they own, as icons**: a small card with the color band and a short name. Transit spaces (the routes) get a road-sign icon, and utilities a bulb or tap. Houses and hotels are marked on the icon, and mortgaged properties are shaded.
- a **"Get out of jail free" card** if they hold one, shown as a **key icon**.

It **never shows another player's cash**. A player's own box may show their own cash.

### 4.4 Money privacy
- The server never sends a player's balance to anyone else's phone.
- When another player's cash matters (a trade, or rent they can't cover), the server checks it and only allows or blocks the action, without revealing the amount. See §5.2 and §6.2.
- All balances are revealed only on the final results screen when the host ends the game early (§7).

### 4.5 Host settings
Only the host's screen has a **settings button** (a gear icon). It opens these options, each with a confirmation (except Pause and Resume):
- **End game:** ends the game early and shows the final results (§7.1).
- **Skip turn:** ends the current player's turn right away, handled the same way as a forfeited turn (§5.7). A host skip **doesn't count** toward the two forfeits that remove a player.
- **Remove player:** the host picks a player, who is removed from the game (§7.5). In the lobby, this simply takes the player off the list and frees their icon. The host can't remove themselves.
- **Pause game / Resume game:** pausing stops every timer (turn, rent and debt, trade answers, mortgage decisions and the roll countdown) and every phone shows "**Paused by the host**". While paused, no one can act except the host resuming or ending the game. On resume each timer carries on from where it stopped. Everyone sees "**The host paused the game.**" and "**The host resumed the game.**"

**[assumed]** The settings are available at any time, including during other players' turns, a trade, or a rent payment.

### 4.6 Color theme
- **PrimeFaces theme:** **Saga** (light) by default. **Arya** (dark) is used automatically when the phone is set to dark mode. PrimeFlex utility classes handle layout and spacing under both themes.
- **Lancaster County accents** are set on top of the theme:

| Role | Color | Used for |
|---|---|---|
| Primary | Barn red `#9B2F2F` | Main buttons (Roll, Buy, Pay), the current-turn outline |
| Secondary | Field green `#4F7942` | Confirmations, the "your turn" banner |
| Board background | Cream `#F5EFE0` | The board and card faces |
| Ink | Dark brown `#3B2F2A` | Text on the board |
| Warning | Harvest gold `#D9A21B` | Countdowns: the 5-second roll timer, the 60-second turn timer and the 30-second timers |

- **Color groups:** brown, light blue, pink and orange on the first half of the board, then red, yellow, green and dark blue. The shades are tuned so every group is distinct for color-blind players. A group's name is printed on each of its cards, so color is never the only clue.
- **Mortgaged properties:** greyed out with a diagonal stripe, on every player's board.
- **Highlighting:** on the Trade, Mortgage and Build screens, the properties a player can tap get a harvest-gold glow while the rest of the board dims.
- **[assumed]** In dark mode, the board keeps its cream background so the color groups read the same, and only the screens around it turn dark.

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
**A player can start a trade only on their own turn.** This includes raising cash for rent, since the lander is always the player whose turn it is. Other players can only answer offers.

1. Tapping *Trade* **dims the board and brightens the other players' names**.
2. The trader taps the player they want to trade with.
3. **Both players' boxes appear side by side.** The trader taps property icons on **either side** to include them, and can add a **cash amount on each side**. "Get out of jail free" cards can be traded like properties.
4. **Cash limits:** a player can't offer more cash than they have. If the trader asks for more than the other player has, the game quietly blocks *Accept* on the other player's screen, without telling the trader why.
5. **Rule checks:** a property can't be traded while **any street in its color group has buildings**, so its icon shows **greyed out**. Mortgaged properties can be traded (§6.5).
6. The other player receives the offer with three choices: **Accept, Decline or Counter**. A counter lets them build their own offer, which goes back to the original trader. Offers can go back and forth **as many times as they like**, until someone accepts or declines. **[assumed]** An offer or counter that gets no answer within 30 seconds is declined automatically, and the trader's turn timer is paused while they wait for an answer.
7. While a trade is open, everyone else sees "**Dean and Sam are trading**", and the game waits.
8. When a trade is accepted, **everyone sees the final deal, including the cash**: "Dean traded Strasburg and $200 to Sam for Lititz."

### 5.5 Mortgage
Tapping *Mortgage* **dims the board so the player's own properties stand out**. **Mortgaged properties show in a different shade.** The Mortgage screen does three things:

1. **Mortgage a property:** the player taps a highlighted property (the first step), then confirms in a box that shows the amount they'll receive (half the printed price) and what it will cost to pay off (the second step). They receive the mortgage amount.
2. **Sell buildings first:** buildings can't be mortgaged. If the color group has any buildings, tapping the property first asks "**Sell all 5 houses on the dark blue group for $500?**". Confirming sells them all evenly (§6.4), then moves on to the mortgage confirmation.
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

### 5.7 Turn timer and forfeited turns
- If the player whose turn it is **makes no move for more than 60 seconds**, **their turn is forfeited**.
- **Any action** restarts the 60 seconds: rolling, buying or passing, opening Trade, Mortgage or Build, tapping a property on those screens, confirming, and so on.
- **[assumed]** The timer pauses while the dice and pawn are animating, during the 5-second rent countdown, and while the player waits for an answer to a trade offer.
- **When a turn is forfeited:**
  - The game moves on to the next player.
  - If the player hadn't rolled, they don't move.
  - A pending *Buy or pass* counts as a pass, and a *Roll again* from doubles is lost.
  - Unconfirmed build or mortgage selections are discarded.
  - **[assumed]** A payment already due to the bank (a tax or a card) is paid automatically, the same way as rent (§6.7).
  - **[assumed]** A player in jail stays there, and the forfeit doesn't count as one of their 3 tries.
  - Everyone sees "**Dean's turn was forfeited.**"
- **Two forfeits in a row** (two of the player's own turns in succession) **remove them from the game** (§7.5). Making any move on a turn resets the count.

## 6. Landing on spaces and money rules

### 6.1 Unowned property: buy or pass (no auctions)
- A box asks "**Buy Strasburg for $120?**" with **Buy** and **Pass**.
- If the player can't afford it, Buy shows "**Not enough cash**" and only Pass works.
- After a pass, the property **stays with the bank** until someone else lands on it and buys it.
- **House rule: no auctions, anywhere in the game,** including bankruptcy (§7.3). This is the group's deliberate choice; don't add auctions back in.

### 6.2 Someone else's property: the owner must call rent
- **Rent isn't paid automatically.** When a pawn lands on another player's unmortgaged property, the **owner's screen shows a *Call rent* button** next to their usual options, even though it isn't their turn.
- **The player who landed gets no reminder.** Their screen just says where they landed, and spotting the rent is the owner's job.
- **Deadline:** the owner must call before **the next dice roll**, whether that's the lander's *Roll again* or the next player's roll. Otherwise the button disappears and **the rent is lost**.
- **5-second guarantee:** after a pawn lands on someone else's property, the next *Roll* or *Roll again* button shows a **5-second countdown** and can't be tapped until it finishes. The countdown appears **only when rent could actually be called**, so other turns aren't slowed down.
- **When called:** the lander sees "**Sam called rent. You owe $35 for Strasburg**" with a **Pay** button. The amount is worked out by the server (§6.3). Everyone sees "**Sam called rent. Dean paid $35.**"
- **Mortgaged properties never show the button.**
- **Can't pay:** the rent box offers **Mortgage, Sell buildings and Trade** so the lander can raise the cash, and **Pay lights up once they have enough**. If there's no way to raise it, they go **bankrupt to the owner** (§7.2).
- **30 seconds to respond:** once rent is called, the lander has **30 seconds** to pay. If they don't, the rent is **paid automatically from their cash**. If their cash isn't enough, the game raises the rest automatically (§6.7).
  - **[assumed]** Each step the lander takes to raise cash themselves restarts the 30 seconds.
  - **[assumed]** The lander's turn timer is paused while the rent is due.
  - Until the rent is paid, the lander can't roll or end their turn.

### 6.3 Rent amounts
- **Street with no buildings:** base rent, **doubled** when one owner holds the whole color group.
- **Street with houses or a hotel:** from the street's rent table.
- **Transit (the routes):** rent rises with how many routes the owner holds (1–4).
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
- **Card spaces:** two decks of 16 cards each, *Market Day* and *Town Hall* (§6.8), shuffled at the start. A drawn card goes to the bottom of its deck. "Get out of jail free" cards stay with the player until used or traded, then return to the bottom of their deck.
- **Taxes:** pay the fixed amount to the bank.
- **Jail:** a player gets out by paying $50 before rolling, by using a card, or by rolling doubles (which moves them but doesn't give another roll). After 3 failed tries they must pay and then move by that roll. A player in jail can still call rent, trade and build. *Go To Jail*, a card, or three doubles send a player straight there, without collecting the $200 for Start.
- **Free Parking:** nothing happens.
- **Starting cash:** $1500 each.

### 6.7 Automatic payment
Used when called rent isn't paid within 30 seconds (§6.2), and **[assumed]** for a bank payment that's due when a turn is forfeited (§5.7).
1. If the player has enough cash, it's paid from their cash.
2. If not, the game raises the rest in this order, stopping as soon as there's enough:
   1. **Sell hotels** back to the bank at half price, one at a time. Each hotel returns 4 houses if the bank has them (§6.4).
   2. **Sell houses** back to the bank at half price, one at a time, keeping to the even-selling rule.
   3. **Mortgage properties**, one at a time, including routes and utilities.
   - Within each step, the game **starts with the cheapest and works upward**: the color group with the lowest building cost first, and the property with the lowest price first. That keeps the most valuable holdings as long as possible.
3. Then it pays. Everyone sees a notice like "**Dean didn't respond. $35 rent was paid automatically to Sam (sold 1 house, mortgaged Strasburg).**" The notice never shows anyone's remaining balance.
4. If the money still isn't enough after everything has been sold and mortgaged, the player goes **bankrupt** to whoever they owe (§7.2, §7.3).

### 6.8 Card decks: Market Day and Town Hall
Two decks of 16 cards with a Lancaster County flavor. **Market Day** cards mostly move the player around the board, and **Town Hall** cards mostly deal in money.

**How cards work:**
- **Drawing:** when a player lands on a card space, the top card is shown to everyone in a box with the deck name, the card text, and an **OK** button for the player who drew it. The card then goes to the bottom of its deck.
- **Moving:** a card that moves a pawn uses the normal landing rules on the new space (buy or pass, call rent, another card, tax).
  - **[assumed]** There are no special rent multipliers on cards. The owner still has to call rent as usual (§6.2).
- **Passing Start:** "Advance to …" moves go forward and collect $200 for passing Start. "Go back" moves and *Go to Jail* never do.
- **Paying:** cards that make a player pay use the usual cash checks. If the player can't pay, they raise the money like rent (§6.2, §6.7).
  - **[assumed]** Being unable to pay a card counts as owing the bank for bankruptcy (§7.3), even for "pay each player" cards.
- **Get out of jail free:** the player keeps the card and shows its key icon (§4.3).

**Market Day** (16 cards)

| # | Card text | Action |
|---|---|---|
| 1 | First in line at Central Market. Advance to Start and collect $200. | Move to Start |
| 2 | You're taking the family for pretzels. Advance to Lititz. | Move to Lititz |
| 3 | Fair season! Advance to Ephrata. If you pass Start, collect $200. | Move to Ephrata |
| 4 | Antique hunting along the river. Advance to Columbia. If you pass Start, collect $200. | Move to Columbia |
| 5 | Sunday drive through farm country. Advance to Bird-in-Hand. If you pass Start, collect $200. | Move to Bird-in-Hand |
| 6 | Heading out of town. Advance to the nearest route. | Move to nearest route |
| 7 | The power flickers during a thunderstorm. Advance to the nearest utility. | Move to nearest utility |
| 8 | Stuck behind a horse and buggy on Route 30. Go back 3 spaces. | Move back 3 |
| 9 | Caught tipping cows in Manheim. Go directly to Jail. Do not pass Start, do not collect $200. | Go to Jail |
| 10 | A neighbor vouches for you at the barn raising. Get out of Jail free. Keep this card until needed or traded. | Get out of jail free |
| 11 | Your handmade quilt sells at the fire company mud sale. Collect $100. | Collect $100 |
| 12 | Your whoopie pie stand has a record Saturday. Collect $150. | Collect $150 |
| 13 | Parking ticket on Queen Street. Pay $15. | Pay $15 |
| 14 | You volunteered to run the fire company carnival. Pay each player $25 for their help. | Pay each player $25 |
| 15 | A windstorm tears through your barns. Pay $25 for each house and $100 for each hotel. | Repairs $25 / $100 |
| 16 | Shortcut to the outlets. Advance to Route 222. If you pass Start, collect $200. | Move to Route 222 |

**Town Hall** (16 cards)

| # | Card text | Action |
|---|---|---|
| 1 | Township paperwork finally approved. Advance to Start and collect $200. | Move to Start |
| 2 | County reassessment goes your way. Collect $200. | Collect $200 |
| 3 | Your tomatoes take first prize at the farm show. Collect $100. | Collect $100 |
| 4 | Your barn insurance finally pays out. Collect $100. | Collect $100 |
| 5 | You sell your great-aunt's old buggy wheels. Collect $50. | Collect $50 |
| 6 | You shoveled the sidewalks at the township building. Collect $25. | Collect $25 |
| 7 | School tax refund. Collect $20. | Collect $20 |
| 8 | Second place in the shoofly pie contest. Collect $10. | Collect $10 |
| 9 | It's your birthday, and everyone brings a pie. Collect $10 from each player. | Collect $10 from each player |
| 10 | The township clerk is a friend of yours. Get out of Jail free. Keep this card until needed or traded. | Get out of jail free |
| 11 | You argued with the zoning board one time too many. Go directly to Jail. Do not pass Start, do not collect $200. | Go to Jail |
| 12 | Your snow plow breaks down in January. Pay $100. | Pay $100 |
| 13 | Youth ball league fees are due. Pay $50. | Pay $50 |
| 14 | A trip to the doctor after the volleyball tournament. Pay $50. | Pay $50 |
| 15 | Library late fees add up. Pay $20. | Pay $20 |
| 16 | The township assesses road repairs. Pay $40 for each house and $115 for each hotel. | Repairs $40 / $115 |

## 7. Ending the game and bankruptcy

### 7.1 How the game ends
- **Normally:** the game continues until **everyone but one player is bankrupt or removed**. That player wins.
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

### 7.5 Removed players
A player is removed after **two forfeited turns in a row** (§5.7), or when **the host removes them** (§4.5).
- **Assets:**
  - Their **cash goes to the bank**.
  - **Buildings go back to the bank's supply.**
  - **Properties become unowned with their mortgages cleared**, and stay with the bank until someone lands on them and buys them. There's no auction.
  - **"Get out of jail free" cards go back to the bottom of their decks.**
- **Removing the player:**
  - Their pawn leaves the board and their name leaves the player list.
  - Everyone sees "**Dean was removed from the game.**"
  - An open trade involving them is cancelled, and rent that could still be called on their properties is lost.
  - If it was their turn, play passes to the next player.
- **[assumed]** The removed player's phone shows "You were removed from the game", and their seat token stops working, so they can't rejoin or watch.
- **[assumed]** If the timer removes the host, the host role passes to the next player in turn order.
- If only one player is left, they win.

## 8. Public notices
Everyone sees short messages for:
- Dice results and moves ("Dean rolled a 7")
- Buying a property ("Dean bought Strasburg")
- Rent: "Sam called rent. Dean paid $35."
- Trades in progress ("Dean and Sam are trading") and accepted trades with full contents, including cash
- Building ("Dean built 3 houses on the orange group") and selling buildings
- Mortgaging and paying off mortgages
- Cards drawn, taxes paid, going to and getting out of jail
- Forfeited turns, host skips, rent paid automatically (with what was sold or mortgaged), and players removed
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
The base package is **`com.landlord`**, so `…rules` means `com.landlord.rules`, and so on.

| Package | What it does | Dependencies |
|---|---|---|
| `…rules` | Game state, commands, events, legality checks, rent, building and selling, mortgages, bankruptcy, liquidation value | JDK only |
| `…session` | Game registry (code → game), seats, icons, host role, reconnect tokens, one lock per game, a scheduler that sends the engine clock ticks for the timers, **per-player views** | `rules` |
| `…live` | WebSockets Next endpoint: receives commands, sends each player their own view and filtered events | `session`, Quarkus |
| `…web` | PrimeFaces views and backing beans for the nickname, invite code and lobby screens, plus dialog fragments | `session`, PrimeFaces |
| `…board` | Loads and checks the board and card data | `rules` |

`rules` must not import Quarkus, JSF or anything else outside the JDK.

### 9.2 Rules engine
- **`Game`:** one mutable object per game, holding the players, positions, cash, ownership, buildings, mortgages, decks, bank supply, the current phase, any rent that can still be called, and any open trade. The session layer guards each game with its own lock, so only one command runs at a time.
- **`Command`:** a sealed interface of player actions: `Roll`, `Buy`, `Pass`, `CallRent`, `PayRent`, `Build(batch)`, `SellBuildings`, `Mortgage`, `PayOffMortgage`, `ProposeTrade`, `AcceptTrade`, `DeclineTrade`, `CounterTrade`, `PayJailFine`, `UseJailCard`, `EndTurn`, `DeclareBankruptcy`, plus the host-only `EndGameEarly`, `SkipTurn` and `RemovePlayer`, and so on.
- **`Game.apply(playerId, command, now)`** checks the command completely before changing anything. It returns the `Event`s it caused, or throws `RejectedException(reason)` and leaves the game unchanged.
- **`Game.tick(now)`** handles every timeout:
  - the turn timer, forfeits and removal after two forfeits
  - automatic rent payment and raising cash
  - automatic trade declines
  - the end of the 5-second countdown

  The session layer calls it about once a second for each game in progress.
- **Time is an input.** Every timer uses the passed-in clock, so tests can control time.
- **Randomness is injected** (a `Dice` interface and seeded deck shuffling), so tests can script exact rolls.
- **`legalActions(state, playerId)`** tells each phone which buttons to enable and which icons to highlight (buildable streets, sellable streets, mortgageable and payable properties, tradeable icons). The server checks every command again when it arrives.

### 9.3 Phases
`Lobby`, `AwaitingRoll`, `RollCountdown` (5 s), `AwaitingBuyDecision`, `RentDue` (called, waiting for payment), `RaisingFunds`, `TradeOpen` (the game waits), `AwaitingEndOrRollAgain`, `GameOver`. The **call-rent window** isn't a phase of its own: it runs alongside the other phases until the next roll. Each waiting phase records a deadline: the 60-second turn timer, the 30-second rent timer or the 30-second trade answer.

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
- A disconnected player shows as "away". The turn timer still applies, so a player who doesn't come back forfeits their turns and is removed after two (§5.7). The host can also skip or remove them (§4.5).

### 9.6 Board and card data
- `src/main/resources/boards/<theme>.json` holds the 40 spaces, names, color groups, prices, rent tables, house costs and taxes.
- `src/main/resources/boards/<theme>-cards.json` holds both decks. Each card has text and an action (`MoveTo`, `MoveBy`, `Collect`, `Pay`, `PayEachPlayer`, `CollectFromEachPlayer`, `Repairs`, `GoToJail`, `JailFreeCard`, `MoveToNearest`), following the lists in §6.8.
- The text and names are our own (§2). The data is checked when the server starts.

### 9.7 Front end
- **PrimeFaces** for:
  - the nickname, icon picker, invite code and lobby screens
  - the host settings menu and its confirmations
  - the dialog boxes: buy/pass, the two-step mortgage confirmations, selling buildings, the build cost confirmation, the trade offer (accept, decline, counter), rent due with its 30-second countdown, and the final results
- **`board.js`**, plain JavaScript drawing an SVG board:
  - pinch-to-zoom, and switching between the upright and sideways layouts
  - the dice rolling across the board and settling in the middle with the total
  - the seven pawn icons (our own SVG drawings), moving one space at a time
  - house and hotel icons on the color strips, and shading for mortgaged properties
  - dimming and highlighting for Trade, Mortgage and Build
  - the player strip or column, the current-turn outline, the player boxes with property icons and the key icon
  - the 5-second countdown on the Roll button, the 60-second turn countdown and the 30-second rent countdown
- Tap targets are at least 44 px, which is why the board needs pinch-to-zoom.

### 9.8 Persistence
v1 keeps games **in memory**, and a restart ends games in progress. Finished or idle games are removed after **[assumed]** 6 hours. Saving games to a database can be added later by serializing `Game`, without changing the rules.

## 10. Non-functional requirements
- **Latency:** an action shows up on every phone within 1 second.
- **Cash privacy:** no message to a phone ever contains another player's balance. An automated test checks this (§11).
- **Security:**
  - the server checks every command, and no phone decides what's legal
  - tokens can't be guessed
  - host-only actions (Start, End game, Skip turn, Remove player) check the host's seat
  - joining closes once the game starts, and a removed player's token stops working
- **Browsers:** current Safari on iOS and Chrome on Android, plus desktop browsers for development.
- **Free hosting:** the server may sleep when idle, so the first person may wait about a minute for it to wake up. That's acceptable.

## 11. Testing
| Layer | Tool | What it covers |
|---|---|---|
| Rules | JUnit 5 + AssertJ | Every rule in §5–§7, using scripted dice and a controlled clock: rent in all its cases, the call-rent window and losing uncalled rent, the 5-second countdown, buy/pass with no auction, surrendered properties returning to the bank unowned and unmortgaged, even building and selling, hotels and the bank shortage, mortgaging and paying off, the 10% rule on transfers, doubles and three doubles, jail, trades with counters and greyed-out properties, both kinds of bankruptcy, liquidation value, the 60-second turn timer and forfeits, removal after two forfeits in a row and where the assets go, automatic rent payment and the selling and mortgaging order, host skip and remove |
| Board data | JUnit | The bundled theme passes the data checks |
| Session/live | `@QuarkusTest` + WebSocket client | Create, join and start; unique icons; the 6-player limit and no late joining; per-player views; **no other player's cash in any message**; rejections go only to the sender; reconnecting; one lock per game |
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
3. **Rules complete:** build and sell with even rules and the bank supply, mortgages, trades with counters, cards, bankruptcy, ending early with liquidation values, the turn timer and forfeits, automatic payment, removing players.
4. **Server:** create and join with invite codes and icons, lobby, host settings, per-player views over WebSocket, the timer scheduler, reconnecting, cash-privacy test.
5. **Phone UI:** board, upright and sideways layouts, dice animation, pawns, player boxes and icons, the Trade, Mortgage and Build screens, the dialogs. Play-tested on real phones over Wi-Fi.
6. **End-to-end tests** with Playwright.
7. **Deploy** to the free host.

## 15. Open questions
Settled:
- **2026-12-05:** 2–6 players, the seven pawn icons, no late joining, the 30-second timers, and the host settings.
- **2026-12-19:** the turn timer is 60 seconds (debt, trade and decision timers stay 30), the host can pause the game, pawns are larger and coloured and walk more slowly, and the turn order is announced at the start.
- **2026-12-08:**
  - trades only on the player's own turn
  - automatic selling from the cheapest upward
  - a host skip doesn't count as a forfeit
  - the Lancaster County board (with Salunga and Brickerville) and the title *Lanco Landlords*
  - the Java base package `com.landlord`

Still open: none. Points marked **[assumed]** in the spec stand unless changed during review.
