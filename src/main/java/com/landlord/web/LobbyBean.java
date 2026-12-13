package com.landlord.web;

import com.landlord.rules.PlayerId;
import com.landlord.session.GameRegistry;
import com.landlord.session.GameSession;
import com.landlord.session.JoinException;
import com.landlord.session.LobbySeatView;
import com.landlord.session.Seat;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import java.io.Serializable;
import java.time.InstantSource;
import java.util.List;

/** Backs lobby.xhtml (the player list, and for the host Start and remove) and the seat check of game.xhtml. */
@Named
@ViewScoped
public class LobbyBean implements Serializable {

    @Inject
    transient HomeService home;

    @Inject
    transient GameRegistry registry;

    @Inject
    transient InstantSource clock;

    private String code;
    private String token;

    /** preRenderView on first load: a visitor without a seat for this code goes to the start page. */
    public void enter() {
        if (FacesContext.getCurrentInstance().isPostback()) {
            return;
        }
        code = HomeService.normalize(code);
        SeatCookies.currentSeatOrRedirect(home, code).ifPresent(seat -> token = seat.token());
    }

    /**
     * preRenderView of game.xhtml: the same seat check as the lobby, and a game that hasn't started yet sends
     * the visitor back to its lobby.
     */
    public void enterGame() {
        if (FacesContext.getCurrentInstance().isPostback()) {
            return;
        }
        code = HomeService.normalize(code);
        SeatCookies.currentSeatOrRedirect(home, code).ifPresent(seat -> {
            token = seat.token();
            if (session().map(s -> s.status() == GameSession.Status.LOBBY).orElse(false)) {
                SeatCookies.redirect("/lobby.xhtml?code=" + code);
            }
        });
    }

    /** The poll: leave for the game once it has started, or for the start page if the seat is gone. */
    public void refresh() {
        if (!seat().isPresent()) {
            SeatCookies.redirect("/index.xhtml");
        } else if (session().map(s -> s.status() != GameSession.Status.LOBBY).orElse(false)) {
            SeatCookies.redirect("/game.xhtml?code=" + code);
        }
    }

    public void start() {
        try {
            session().orElseThrow(() -> new JoinException(HomeService.NO_SUCH_GAME)).start(token, clock.instant());
            SeatCookies.redirect("/game.xhtml?code=" + code);
        } catch (JoinException e) {
            error(e.getMessage());
        }
    }

    public void remove(String playerId) {
        try {
            session().orElseThrow(() -> new JoinException(HomeService.NO_SUCH_GAME))
                    .removeFromLobby(token, new PlayerId(playerId), clock.instant());
        } catch (JoinException e) {
            error(e.getMessage());
        }
    }

    public List<LobbySeatView> getPlayers() {
        return session().map(GameSession::lobby).orElse(List.of());
    }

    public String icon(LobbySeatView seat) {
        return PawnIcons.icon(seat.pawn());
    }

    public boolean isHost() {
        return seat().flatMap(s -> session().map(g -> g.host().equals(s.id()))).orElse(false);
    }

    public boolean isCanStart() {
        int n = getPlayers().size();
        return isHost() && n >= 2 && n <= 6;
    }

    private java.util.Optional<GameSession> session() {
        return registry.find(code);
    }

    private java.util.Optional<Seat> seat() {
        return home.seat(code, token);
    }

    private static void error(String message) {
        FacesContext.getCurrentInstance().addMessage(null,
                new FacesMessage(FacesMessage.SEVERITY_ERROR, message, null));
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }
}
