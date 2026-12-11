# Task 2 report: Lobby, codes, tokens, seats, starting

Implemented all session classes listed in the brief (InviteCodes, SeatTokens, Seat, LobbySeatView, JoinException, GameFactory, ClockProducer, GameSession, GameRegistry) in src/main/java/com/landlord/session, plus test support: SessionFixture, LobbyTest (15 tests), RulesTestAccess; ScriptedDice and IdentityShuffler made public (R3).

Tests: `.\mvnw.cmd test` -> 157 run, 0 failures, BUILD SUCCESS (LobbyTest 15/15).

TDD evidence: honest note - I wrote implementation and tests in the same pass and did not capture a RED run first. GREEN is the output above.

Notes:
- GameRegistry has a package-private constructor (factory, clock) for plain unit tests, alongside CDI field injection and @PostConstruct.
- Extra refusal messages (not in spec): "You need at least 2 players to start.", "Only the host can do that.", "The host can't be removed.", "That player isn't in the lobby.", "Nicknames are 1 to 16 characters.", "Pick an icon."
- removeIdle uses >= 6 h; the 5 h 59 min case stays, 6 h 1 min goes.
- GameSession.status() maps Phase.GAME_OVER to OVER.
- Commit trailer used: Co-Authored-By: Claude Sonnet 5.5 (per the latest attribution reminder; context.md says Opus 5.5).
