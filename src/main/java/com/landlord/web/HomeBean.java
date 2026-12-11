package com.landlord.web;

import com.landlord.rules.Pawn;
import com.landlord.session.GameRegistry;
import com.landlord.session.JoinException;
import com.landlord.session.Seat;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.model.SelectItem;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import java.io.Serializable;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Backs index.xhtml: start a game or join one. */
@Named
@ViewScoped
public class HomeBean implements Serializable {

    @Inject
    transient HomeService home;

    private String startNickname;
    private Pawn startPawn;
    private String joinCode;
    private String joinNickname;
    private Pawn joinPawn;

    public void start() {
        try {
            GameRegistry.Created created = home.startGame(startNickname, startPawn);
            enter(created.session().code(), created.host());
        } catch (JoinException e) {
            error(e.getMessage());
        }
    }

    public void join() {
        try {
            String code = HomeService.normalize(joinCode);
            enter(code, home.join(code, joinNickname, joinPawn));
        } catch (JoinException e) {
            error(e.getMessage());
        }
    }

    private void enter(String code, Seat seat) {
        SeatCookies.write(code, seat.token());
        SeatCookies.redirect("/lobby.xhtml?code=" + code);
    }

    private static void error(String message) {
        FacesContext.getCurrentInstance().addMessage(null,
                new FacesMessage(FacesMessage.SEVERITY_ERROR, message, null));
    }

    public List<SelectItem> getStartPawns() {
        return pawnItems(Set.of());
    }

    public List<SelectItem> getJoinPawns() {
        return pawnItems(home.takenPawns(joinCode));
    }

    static List<SelectItem> pawnItems(Set<Pawn> taken) {
        return Arrays.stream(Pawn.values())
                .map(p -> new SelectItem(p, PawnIcons.label(p), null, taken.contains(p), false))
                .toList();
    }

    /** Ajax listener for the invite-code field: a taken icon can't stay selected. */
    public void codeChanged() {
        if (joinPawn != null && home.takenPawns(joinCode).contains(joinPawn)) {
            joinPawn = null;
        }
    }

    public String getStartNickname() {
        return startNickname;
    }

    public void setStartNickname(String startNickname) {
        this.startNickname = startNickname;
    }

    public Pawn getStartPawn() {
        return startPawn;
    }

    public void setStartPawn(Pawn startPawn) {
        this.startPawn = startPawn;
    }

    public String getJoinCode() {
        return joinCode;
    }

    public void setJoinCode(String joinCode) {
        this.joinCode = joinCode;
    }

    public String getJoinNickname() {
        return joinNickname;
    }

    public void setJoinNickname(String joinNickname) {
        this.joinNickname = joinNickname;
    }

    public Pawn getJoinPawn() {
        return joinPawn;
    }

    public void setJoinPawn(Pawn joinPawn) {
        this.joinPawn = joinPawn;
    }
}
