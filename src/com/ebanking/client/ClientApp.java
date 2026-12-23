package com.ebanking.client;

import com.ebanking.common.Connection;
import com.ebanking.common.I18n;
import com.ebanking.ui.PageHost;
import com.ebanking.ui.Theme;

import javax.swing.*;
import java.awt.*;

/**
 * Application client UstoPay (interface graphique Swing).
 *
 *   java -cp out com.ebanking.client.ClientApp [--host localhost] [--port 1099]
 */
public class ClientApp {

    private final JFrame frame = new JFrame("UstoPay");
    private final PageHost host = new PageHost();
    final int topInset;

    ClientApp() {
        topInset = Theme.prepareFrame(frame);
        // EXIT : l'objet distant exporté pour les notifications garderait sinon la JVM en vie.
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.BG); // suit le thème actif
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        root.add(host);
        frame.setContentPane(root);
        frame.setMinimumSize(new Dimension(1000, 720));
        frame.setSize(1200, 820);
        frame.setLocationRelativeTo(null);
        showLogin(null);
        frame.setVisible(true);
    }

    void showLogin(String prefillAccount) {
        host.show(new LoginView(this, prefillAccount), -1);
    }

    void showDashboard(Session s) {
        host.show(new ClientShell(this, s), 1);
    }

    /** Après un changement de langue ou de thème : reconstruit l'écran affiché, sans déconnecter le client. */
    void restyle() {
        frame.setTitle(I18n.tr("UstoPay"));
        Theme.style(frame);
        JComponent current = host.current();
        if (current instanceof ClientShell) {
            ClientShell old = (ClientShell) current;
            int page = old.currentPage();
            old.detach();
            ClientShell next = new ClientShell(this, old.session, page);
            host.show(next, 0);
        } else {
            String prefill = current instanceof LoginView ? ((LoginView) current).prefill() : null;
            host.show(new LoginView(this, prefill), 0);
        }
        frame.repaint();
    }

    JFrame frame() { return frame; }

    public static void main(String[] args) {
        Connection.configure(args);
        Theme.install("UstoPay");
        SwingUtilities.invokeLater(ClientApp::new);
    }
}
