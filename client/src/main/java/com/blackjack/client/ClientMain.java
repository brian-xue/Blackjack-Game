package com.blackjack.client;

import com.blackjack.client.controller.GameController;
import com.blackjack.client.ui.MainFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Starts the Swing client
 
 * java -jar client/target/client.jar [host] [port]      defaults: localhost 5050
 */
public class ClientMain {

    public static void main(String[] args) {
        if (args.length > 2 || (args.length > 0 && (args[0].equals("-h") || args[0].equals("--help")))) {
            usage();
            return;
        }
        String host = args.length > 0 ? args[0] : GameController.DEFAULT_HOST;
        int port = GameController.DEFAULT_PORT;
        if (args.length > 1) {
            try {
                port = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                port = -1;
            }
            if (port < 1 || port > 65_535) {
                System.err.println("Not a valid port: " + args[1]);
                usage();
                System.exit(2);
            }
        }

        // Use the computer's own look (Aqua on a Mac, Windows style on Windows).
        // If that fails for any reason, Swing's default look is fine.
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // keep the default look and feel
        }

        // Swing objects must be created on the EDT. Nothing connects yet: the controller
        // connects on the first Login / Register click, off the EDT.
        final String serverHost = host;
        final int serverPort = port;
        SwingUtilities.invokeLater(() -> new MainFrame(serverHost, serverPort).setVisible(true));
    }

    private static void usage() {
        System.err.println("Usage: java -jar client.jar [host] [port]");
        System.err.println("  host  server address (default " + GameController.DEFAULT_HOST + ")");
        System.err.println("  port  server port    (default " + GameController.DEFAULT_PORT + ")");
    }
}
