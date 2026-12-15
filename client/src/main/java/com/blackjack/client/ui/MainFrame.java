package com.blackjack.client.ui;

import com.blackjack.client.controller.GameController;
import com.blackjack.client.net.ServerConnection;
import com.blackjack.protocol.Payloads;
import com.blackjack.protocol.TableSnapshot;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

/**
 * Top-level window . Swaps between four screens with a CardLayout and implements
 * GameView, so the controller can tell it what to show.

 * Every GameView method is already called on the EDT, so nothing here needs invokeLater.
 */
public class MainFrame extends JFrame implements GameController.GameView {

    // names of the CardLayout cards
    private static final String LOGIN = "login";
    private static final String LOBBY = "lobby";
    private static final String WAITING = "waiting";
    private static final String TABLE = "table";

    private final CardLayout cards = new CardLayout();
    private final JPanel root = new JPanel(cards);
    private final GameController controller;

    private final LoginPanel loginPanel;
    private final LobbyPanel lobbyPanel;
    private final WaitingRoomPanel waitingRoomPanel;
    private final TablePanel tablePanel;

    public MainFrame(String host, int port) {
        super("Blackjack");
        controller = new GameController(new ServerConnection(), this, host, port);

        loginPanel = new LoginPanel(controller);
        lobbyPanel = new LobbyPanel(controller);
        waitingRoomPanel = new WaitingRoomPanel(controller);
        tablePanel = new TablePanel(controller);

        root.add(loginPanel, LOGIN);
        root.add(lobbyPanel, LOBBY);
        root.add(waitingRoomPanel, WAITING);
        root.add(tablePanel, TABLE);
        setContentPane(root);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                controller.shutdown();
                dispose();
                System.exit(0);
            }
        });
        setPreferredSize(new Dimension(1000, 700));
        pack();
        setLocationRelativeTo(null);
        showLogin();
    }

    //  GameView

    @Override
    public void showLogin() {
        tablePanel.stopCountdown(); 
        loginPanel.reset();
        show(LOGIN);    
    }

    @Override
    public void showLobby(String username, long chips) {
        loginPanel.setBusy(false);
        tablePanel.stopCountdown();
        lobbyPanel.setUser(username, chips);
        show(LOBBY);
    }

    @Override
    public void showWaitingRoom(Payloads.RoomUpdate room, boolean isHost) {
        lobbyPanel.setBusy(false);
        tablePanel.stopCountdown();   // the room can come back here after a round nobody bet on
        waitingRoomPanel.update(room, isHost);
        show(WAITING);
    }

    @Override
    public void showTable() {
        lobbyPanel.setBusy(false);
        show(TABLE);
    }

    @Override
    public void render(TableSnapshot snapshot) {
        tablePanel.render(snapshot);
    }

    @Override
    public void showRoundResult(Payloads.RoundResult result) {
        tablePanel.showRoundResult(result);
    }

    @Override
    public void updateBalance(long chips) {
        lobbyPanel.setBalance(chips);
        tablePanel.setBalance(chips);
    }

    @Override
    public void showError(String text) {
        loginPanel.setBusy(false);
        lobbyPanel.setBusy(false);

        // ActionBar disables its buttons on a click and waits for the next table. A rejected
        // action sends only this error, so redraw the last table to bring the buttons back.
        if (controller.screen() == GameController.Screen.TABLE && controller.lastSnapshot() != null) {
            tablePanel.render(controller.lastSnapshot());
        }

        if (controller.screen() == GameController.Screen.LOGIN) {
            loginPanel.showError(text);   // the red line under the form, no popup
        } else {
            JOptionPane.showMessageDialog(this, text, "Blackjack", JOptionPane.WARNING_MESSAGE);
        }
    }

    //  helpers

    private void show(String card) {
        cards.show(root, card);
    }
}
