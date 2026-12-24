package com.luqili.htools.jporttest;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 端口扫描桌面界面：输入目标与参数，点击开始即可扫描并实时展示开放端口及其协议。
 */
public class PortScannerUI extends JFrame {

    private final JTextField addressField = new JTextField("127.0.0.1", 14);
    private final JTextField startPortField = new JTextField("0", 5);
    private final JTextField endPortField = new JTextField("65535", 5);
    private final JTextField timeoutField = new JTextField("1500", 5);
    private final JTextField threadsField = new JTextField("128", 5);
    private final JButton startButton = new JButton("开始扫描");
    private final JButton stopButton = new JButton("停止");
    private final JProgressBar progressBar = new JProgressBar();
    private final JLabel statusLabel = new JLabel("就绪");
    private final JTextArea resultArea = new JTextArea();

    private final AtomicInteger openCount = new AtomicInteger();
    private volatile PortScanner scanner;

    public PortScannerUI() {
        super("JPortTest 端口扫描工具");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));

        add(buildFormPanel(), BorderLayout.NORTH);

        resultArea.setEditable(false);
        resultArea.setLineWrap(true);
        JScrollPane scrollPane = new JScrollPane(resultArea);
        scrollPane.setBorder(BorderFactory.createTitledBorder("开放端口"));
        add(scrollPane, BorderLayout.CENTER);

        JPanel southPanel = new JPanel(new BorderLayout(8, 4));
        southPanel.setBorder(BorderFactory.createEmptyBorder(0, 8, 8, 8));
        southPanel.add(progressBar, BorderLayout.NORTH);
        southPanel.add(statusLabel, BorderLayout.CENTER);
        add(southPanel, BorderLayout.SOUTH);

        stopButton.setEnabled(false);
        startButton.addActionListener(e -> startScan());
        stopButton.addActionListener(e -> stopScan());

        setSize(640, 480);
        setLocationRelativeTo(null);
    }

    private JPanel buildFormPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.anchor = GridBagConstraints.WEST;

        c.gridx = 0;
        c.gridy = 0;
        panel.add(new JLabel("地址:"), c);
        c.gridx = 1;
        panel.add(addressField, c);
        c.gridx = 2;
        panel.add(new JLabel("起始端口:"), c);
        c.gridx = 3;
        panel.add(startPortField, c);
        c.gridx = 4;
        panel.add(new JLabel("结束端口:"), c);
        c.gridx = 5;
        panel.add(endPortField, c);

        c.gridx = 0;
        c.gridy = 1;
        panel.add(new JLabel("超时(ms):"), c);
        c.gridx = 1;
        panel.add(timeoutField, c);
        c.gridx = 2;
        panel.add(new JLabel("线程数:"), c);
        c.gridx = 3;
        panel.add(threadsField, c);
        c.gridx = 4;
        panel.add(startButton, c);
        c.gridx = 5;
        panel.add(stopButton, c);
        return panel;
    }

    private void startScan() {
        final String address = addressField.getText().trim();
        final int startPort;
        final int endPort;
        final int timeout;
        final int threads;
        try {
            startPort = Integer.parseInt(startPortField.getText().trim());
            endPort = Integer.parseInt(endPortField.getText().trim());
            timeout = Integer.parseInt(timeoutField.getText().trim());
            threads = Integer.parseInt(threadsField.getText().trim());
        } catch (NumberFormatException e) {
            showError("端口、超时、线程数必须为整数。");
            return;
        }
        if (address.isEmpty()) {
            showError("地址不能为空。");
            return;
        }
        if (startPort < 0 || endPort > 65535 || startPort > endPort) {
            showError("端口范围不合法，需满足 0 <= 起始端口 <= 结束端口 <= 65535。");
            return;
        }
        if (timeout <= 0 || threads <= 0 || threads > 1024) {
            showError("超时需大于 0，线程数需在 1~1024 之间。");
            return;
        }

        openCount.set(0);
        resultArea.setText("");
        progressBar.setValue(0);
        progressBar.setMaximum(endPort - startPort + 1);
        statusLabel.setText("扫描中...");
        startButton.setEnabled(false);
        stopButton.setEnabled(true);

        PortScanner current = new PortScanner(address, timeout);
        scanner = current;
        current.scan(startPort, endPort, threads, new PortScanner.Listener() {
            @Override
            public void onPortOpen(int port, String protocol) {
                openCount.incrementAndGet();
                SwingUtilities.invokeLater(() ->
                        resultArea.append(address + ":" + port + "  [" + protocol + "]\n"));
            }

            @Override
            public void onProgress(int scanned, int total) {
                // 节流，避免高频回调阻塞界面线程
                if (scanned % 64 != 0 && scanned != total) {
                    return;
                }
                SwingUtilities.invokeLater(() -> {
                    progressBar.setValue(scanned);
                    statusLabel.setText(String.format("扫描中... %d/%d，已发现 %d 个开放端口",
                            scanned, total, openCount.get()));
                });
            }

            @Override
            public void onFinished(boolean cancelled, int openTotal) {
                SwingUtilities.invokeLater(() -> {
                    progressBar.setValue(progressBar.getMaximum());
                    statusLabel.setText((cancelled ? "已停止，" : "扫描完成，")
                            + "共发现 " + openTotal + " 个开放端口");
                    startButton.setEnabled(true);
                    stopButton.setEnabled(false);
                    scanner = null;
                });
            }
        });
    }

    private void stopScan() {
        PortScanner current = scanner;
        if (current != null) {
            current.cancel();
            statusLabel.setText("正在停止...");
            stopButton.setEnabled(false);
        }
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(this, message, "参数错误", JOptionPane.WARNING_MESSAGE);
    }

    @Override
    public void dispose() {
        PortScanner current = scanner;
        if (current != null) {
            current.cancel();
        }
        super.dispose();
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // 使用默认外观
        }
        SwingUtilities.invokeLater(() -> new PortScannerUI().setVisible(true));
    }
}
