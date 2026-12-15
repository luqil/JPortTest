package com.luqili.htools.jporttest;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

/**
 * 开放端口协议探测。
 * 先读取服务端主动推送的 Banner（SSH/FTP/SMTP/POP3/IMAP/MySQL 等），
 * 无 Banner 时按 TLS -> HTTP -> Redis 顺序发送轻量探测请求。
 * 仅做协议识别，不进行任何漏洞利用或认证尝试。
 */
public class ProtocolDetector {

    private static final int MAX_READ = 256;

    public static String detect(String host, int port, int timeout) {
        byte[] banner = readBanner(host, port, timeout);
        if (banner.length > 0) {
            return identifyBanner(banner);
        }
        if (isTls(host, port, timeout)) {
            return (port == 443 || port == 8443) ? "HTTPS" : "TLS";
        }
        String http = probe(host, port, timeout,
                ("HEAD / HTTP/1.0\r\nHost: " + host + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        if (http.startsWith("HTTP/")) {
            return "HTTP";
        }
        String redis = probe(host, port, timeout, "PING\r\n".getBytes(StandardCharsets.US_ASCII));
        if (redis.startsWith("+PONG")) {
            return "Redis";
        }
        return "未知";
    }

    /** 读取服务端 Banner；无数据时返回空数组。 */
    private static byte[] readBanner(String host, int port, int timeout) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeout);
            socket.setSoTimeout(timeout);
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buf = new byte[MAX_READ];
            try {
                int n = in.read(buf);
                if (n > 0) {
                    data.write(buf, 0, n);
                    // 已有数据后只短暂等待后续分片，避免拖慢扫描
                    socket.setSoTimeout(200);
                    while (data.size() < MAX_READ && (n = in.read(buf)) > 0) {
                        data.write(buf, 0, n);
                    }
                }
            } catch (IOException ignored) {
                // 读取超时或连接关闭，返回已读到的内容
            }
            return data.toByteArray();
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private static String identifyBanner(byte[] banner) {
        // MySQL 初始握手包：3 字节长度 + 1 字节序号 + 协议版本 0x0A + 服务端版本字符串
        if (banner.length > 5 && banner[4] == 0x0A) {
            StringBuilder version = new StringBuilder();
            for (int i = 5; i < banner.length && banner[i] != 0; i++) {
                version.append((char) (banner[i] & 0xFF));
            }
            return "MySQL (" + version + ")";
        }
        String text = new String(banner, StandardCharsets.ISO_8859_1).trim();
        if (text.startsWith("SSH-")) {
            return "SSH (" + text.replaceFirst("^SSH-[\\d.]+-", "") + ")";
        }
        if (text.startsWith("220")) {
            String upper = text.toUpperCase();
            return (upper.contains("ESMTP") || upper.contains("SMTP")) ? "SMTP" : "FTP";
        }
        if (text.startsWith("+OK")) {
            return "POP3";
        }
        if (text.startsWith("* OK")) {
            return "IMAP";
        }
        if (text.startsWith("HTTP/")) {
            return "HTTP";
        }
        return "未知 (" + printable(text, 40) + ")";
    }

    private static boolean isTls(String host, int port, int timeout) {
        try {
            SSLSocket socket = (SSLSocket) trustAllFactory().createSocket();
            try (Socket s = socket) {
                s.connect(new InetSocketAddress(host, port), timeout);
                s.setSoTimeout(timeout);
                socket.startHandshake();
                return true;
            }
        } catch (IOException e) {
            return false;
        }
    }

    /** 仅用于识别对端是否支持 TLS，需要接受自签名证书，不用于传输真实数据。 */
    private static SSLSocketFactory trustAllFactory() {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }}, new SecureRandom());
            return context.getSocketFactory();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 发送探测请求并返回响应文本，失败返回空串。 */
    private static String probe(String host, int port, int timeout, byte[] request) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeout);
            socket.setSoTimeout(timeout);
            OutputStream out = socket.getOutputStream();
            out.write(request);
            out.flush();
            byte[] buf = new byte[MAX_READ];
            int n = socket.getInputStream().read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.ISO_8859_1) : "";
        } catch (IOException e) {
            return "";
        }
    }

    private static String printable(String text, int maxLength) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length() && sb.length() < maxLength; i++) {
            char c = text.charAt(i);
            sb.append(c >= 0x20 && c < 0x7F ? c : '.');
        }
        return sb.toString();
    }
}
