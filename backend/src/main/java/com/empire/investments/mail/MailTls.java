package com.empire.investments.mail;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * TLS for the mail server when the app connects to it by another address than its name (on the live server the mail
 * server is on the same machine, so the app connects to 127.0.0.1: the public name goes through Cloudflare, which
 * carries only web traffic).
 *
 * The certificate must be valid (a public certificate authority) and name the mail server's real name, or be one of
 * the pinned certificates (SHA-256 of the certificate): the sending ports use a self-signed certificate.
 */
final class MailTls {
    private MailTls() { }

    static SSLSocketFactory factory(String expectedName, Set<String> pins) {
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);
            X509TrustManager sys = null;
            for (TrustManager t : tmf.getTrustManagers()) if (t instanceof X509TrustManager x) sys = x;
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{new Checker(sys, expectedName, pins)}, null);
            return new NamedFactory(ctx.getSocketFactory(), expectedName);
        } catch (Exception e) {
            throw new IllegalStateException("Could not set up mail TLS", e);
        }
    }

    static String sha256(X509Certificate c) throws CertificateException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(c.getEncoded()));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new CertificateException(e);
        }
    }

    /** A certificate name (maybe *.example.com) covers the host. */
    static boolean nameMatches(String pattern, String host) {
        String p = pattern.toLowerCase(Locale.ROOT), h = host.toLowerCase(Locale.ROOT);
        if (p.startsWith("*.")) {
            int dot = h.indexOf('.');
            return dot > 0 && h.substring(dot).equals(p.substring(1));
        }
        return p.equals(h);
    }

    static boolean names(X509Certificate c, String host) throws CertificateParsingException {
        if (c.getSubjectAlternativeNames() != null)
            for (List<?> san : c.getSubjectAlternativeNames())
                if (Integer.valueOf(2).equals(san.get(0)) && nameMatches(String.valueOf(san.get(1)), host)) return true;
        return false;
    }

    private record Checker(X509TrustManager sys, String expectedName, Set<String> pins) implements X509TrustManager {
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("not a server");
        }

        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            if (chain == null || chain.length == 0) throw new CertificateException("The mail server sent no certificate");
            String fp = sha256(chain[0]);
            if (pins.contains(fp)) {
                chain[0].checkValidity();
                return;
            }
            if (sys == null) throw new CertificateException("No trusted certificates on this server");
            try {
                sys.checkServerTrusted(chain, authType);
            } catch (CertificateException e) {
                throw new CertificateException("The mail server's certificate is not trusted (SHA-256 " + fp + ")", e);
            }
            if (!names(chain[0], expectedName))
                throw new CertificateException("The mail server's certificate is not for " + expectedName + " (SHA-256 " + fp + ")");
        }

        @Override public X509Certificate[] getAcceptedIssuers() { return sys == null ? new X509Certificate[0] : sys.getAcceptedIssuers(); }
    }

    /** Sends the mail server's real name (SNI), whatever address the socket connects to. */
    private static final class NamedFactory extends SSLSocketFactory {
        private final SSLSocketFactory d;
        private final String name;

        NamedFactory(SSLSocketFactory d, String name) { this.d = d; this.name = name; }

        private Socket named(Socket s) {
            if (s instanceof SSLSocket ss) {
                SSLParameters p = ss.getSSLParameters();
                p.setServerNames(List.of(new SNIHostName(name)));
                ss.setSSLParameters(p);
            }
            return s;
        }

        @Override public String[] getDefaultCipherSuites() { return d.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return d.getSupportedCipherSuites(); }
        @Override public Socket createSocket() throws IOException { return named(d.createSocket()); }
        @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return named(d.createSocket(s, name, port, autoClose));
        }
        @Override public Socket createSocket(String host, int port) throws IOException { return named(d.createSocket(host, port)); }
        @Override public Socket createSocket(String host, int port, InetAddress la, int lp) throws IOException {
            return named(d.createSocket(host, port, la, lp));
        }
        @Override public Socket createSocket(InetAddress host, int port) throws IOException { return named(d.createSocket(host, port)); }
        @Override public Socket createSocket(InetAddress a, int port, InetAddress la, int lp) throws IOException {
            return named(d.createSocket(a, port, la, lp));
        }
    }
}
