package cz.fsync.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.PrintWriter;
import java.io.StringWriter;

public class ConnectionProgressDialog extends JDialog {

    private final JTextArea logArea = new JTextArea();
    private final JButton cancelButton = new JButton("Cancel");
    private boolean failed;

    public ConnectionProgressDialog(Frame owner, ActionListener cancelAction) {
        super(owner, "Connection log", false);

        setIconImage(loadApplicationIcon());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setResizable(true);
        setSize(700, 450);
        setLocationRelativeTo(owner);
        initUi(cancelAction);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (failed) {
                    dispose();
                } else {
                    cancelAction.actionPerformed(
                            new java.awt.event.ActionEvent(
                                    ConnectionProgressDialog.this,
                                    java.awt.event.ActionEvent.ACTION_PERFORMED,
                                    "cancel"));
                }
            }
        });
    }

    private Image loadApplicationIcon() {
        java.net.URL iconUrl = getClass().getResource("/icons/filesync.png");
        return iconUrl == null ? null : new ImageIcon(iconUrl).getImage();
    }

    private void initUi(ActionListener cancelAction) {
        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane logScroll = new JScrollPane(
                logArea,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        content.add(logScroll, BorderLayout.CENTER);

        cancelButton.addActionListener(cancelAction);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.add(cancelButton);
        content.add(buttons, BorderLayout.SOUTH);

        setContentPane(content);
    }

    public void setMessage(String message) {
        logArea.append(message + System.lineSeparator());
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    public void setFailure(String errorMessage) {
        failed = true;
        logArea.append("ERROR: " + errorMessage + System.lineSeparator());
        logArea.setCaretPosition(logArea.getDocument().getLength());

        for (java.awt.event.ActionListener listener : cancelButton.getActionListeners()) {
            cancelButton.removeActionListener(listener);
        }
        cancelButton.setText("Close");
        cancelButton.addActionListener(event -> dispose());
    }

    public void setFailure(Throwable error) {
        failed = true;
        logArea.append("ERROR: " + error.getClass().getName() + ": " + errorMessage(error)
                + System.lineSeparator());

        Throwable cause = error;
        while (cause != null) {
            String message = cause.getMessage();
            logArea.append("CAUSE: " + cause.getClass().getName()
                    + (message == null || message.isBlank() ? "" : ": " + message)
                    + System.lineSeparator());
            cause = cause.getCause();
        }

        logArea.append("STACK TRACE:" + System.lineSeparator());
        StringWriter stackTrace = new StringWriter();
        error.printStackTrace(new PrintWriter(stackTrace));
        logArea.append(stackTrace.toString());
        logArea.setCaretPosition(logArea.getDocument().getLength());

        for (java.awt.event.ActionListener listener : cancelButton.getActionListeners()) {
            cancelButton.removeActionListener(listener);
        }
        cancelButton.setText("Close");
        cancelButton.addActionListener(event -> dispose());
    }

    private String errorMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank()
                ? error.getClass().getSimpleName()
                : message;
    }
}
