package xyz.uwutils.backend;

import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** TLS-pinned HTTPS client for the UwUtils backend. */
public final class BackendApi {

    public static final String HOST = "124.198.128.81";
    public static final int PORT = 9443;
    /** SHA-256 of the backend's self-signed certificate DER. */
    public static final String CERT_SHA256 =
            "8bdebe4deafae13a13d7710774a170b8e81442f4cacd34afec06292d3ea0101a";
    private static final String BASE = "https://" + HOST + ":" + PORT;

    private static SSLContext pinnedContext;

    private BackendApi() {
    }

    public static final class Response {
        public final int status;
        public final String body;
        public final com.google.gson.JsonObject json;

        Response(int status, String body, com.google.gson.JsonObject json) {
            this.status = status;
            this.body = body;
            this.json = json;
        }

        public boolean ok() {
            return status >= 200 && status < 300 && json != null
                    && json.has("ok") && json.get("ok").getAsBoolean();
        }

        public String error() {
            if (json != null && json.has("error") && !json.get("error").isJsonNull()) {
                return json.get("error").getAsString();
            }
            return "http_" + status;
        }

        public String message() {
            if (json != null && json.has("message") && !json.get("message").isJsonNull()) {
                return json.get("message").getAsString();
            }
            return "";
        }
    }

    private static synchronized SSLContext context() throws Exception {
        if (pinnedContext != null) {
            return pinnedContext;
        }
        final byte[] expected = Crypto.hexDecode(CERT_SHA256);
        TrustManager[] managers = new TrustManager[]{new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType)
                    throws java.security.cert.CertificateException {
                if (chain == null || chain.length == 0) {
                    throw new java.security.cert.CertificateException("no certificate presented");
                }
                try {
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    byte[] actual = digest.digest(chain[0].getEncoded());
                    if (!MessageDigest.isEqual(expected, actual)) {
                        throw new java.security.cert.CertificateException("backend certificate pin mismatch");
                    }
                } catch (java.security.cert.CertificateException exception) {
                    throw exception;
                } catch (Exception exception) {
                    throw new java.security.cert.CertificateException("certificate check failed");
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }};
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, managers, null);
        pinnedContext = context;
        return context;
    }

    private static final HostnameVerifier PINNED_VERIFIER = new HostnameVerifier() {
        @Override
        public boolean verify(String hostname, SSLSession session) {
            return HOST.equals(hostname);
        }
    };

    public static Response request(String method, String path, String body, String token) {
        HttpsURLConnection connection = null;
        try {
            connection = (HttpsURLConnection) new java.net.URL(BASE + path).openConnection();
            connection.setSSLSocketFactory(context().getSocketFactory());
            connection.setHostnameVerifier(PINNED_VERIFIER);
            connection.setRequestMethod(method);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "UwUtils/1.0.1");
            if (token != null) {
                connection.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (body != null) {
                byte[] payload = body.getBytes("UTF-8");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(payload.length);
                java.io.OutputStream output = connection.getOutputStream();
                output.write(payload);
                output.flush();
                output.close();
            }
            int status = connection.getResponseCode();
            java.io.InputStream stream = status >= 400
                    ? connection.getErrorStream() : connection.getInputStream();
            String text = readAll(stream);
            com.google.gson.JsonObject json = null;
            if (text != null && text.length() > 0) {
                try {
                    com.google.gson.JsonElement parsed =
                            new com.google.gson.JsonParser().parse(text);
                    if (parsed != null && parsed.isJsonObject()) {
                        json = parsed.getAsJsonObject();
                    }
                } catch (Exception ignored) {
                }
            }
            Response response = new Response(status, text == null ? "" : text, json);
            if (token != null && status == 401 && !response.ok()) {
                String error = response.error();
                if ("invalid_token".equals(error) || "session_expired".equals(error)
                        || "session_replaced".equals(error) || "account_disabled".equals(error)) {
                    AuthManager.sessionRejected(token, error);
                }
            }
            return response;
        } catch (Exception exception) {
            return new Response(0, exception.getClass().getSimpleName() + ": "
                    + String.valueOf(exception.getMessage()), null);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readAll(java.io.InputStream stream) throws java.io.IOException {
        if (stream == null) {
            return "";
        }
        try {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            int total = 0;
            while ((read = stream.read(chunk)) > 0) {
                total += read;
                if (total > 2 * 1024 * 1024) {
                    break;
                }
                buffer.write(chunk, 0, read);
            }
            return new String(buffer.toByteArray(), "UTF-8");
        } finally {
            stream.close();
        }
    }

    public static String encodePath(String value) {
        try {
            return java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception exception) {
            return value;
        }
    }

    /* -------------------------------------------------------------- auth */

    public static Response register(String username, String password) {
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.addProperty("username", username);
        payload.addProperty("password", password);
        return request("POST", "/v1/auth/register", payload.toString(), null);
    }

    public static Response challenge(String username) {
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.addProperty("username", username);
        return request("POST", "/v1/auth/challenge", payload.toString(), null);
    }

    public static Response login(String username, String nonce, String proof) {
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.addProperty("username", username);
        payload.addProperty("nonce", nonce);
        payload.addProperty("proof", proof);
        return request("POST", "/v1/auth/login", payload.toString(), null);
    }

    public static Response logout(String token) {
        return request("POST", "/v1/auth/logout", "{}", token);
    }

    public static Response session(String token) {
        return request("GET", "/v1/session", null, token);
    }

    public static Response markTutorialSeen(String token, boolean seen) {
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.addProperty("seen", seen);
        return request("POST", "/v1/session/tutorial", payload.toString(), token);
    }

    /* ------------------------------------------------------------- state */

    public static Response getState(String token) {
        return request("GET", "/v1/state", null, token);
    }

    public static Response putState(String token, com.google.gson.JsonObject state) {
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.add("state", state);
        return request("PUT", "/v1/state", payload.toString(), token);
    }

    /* ----------------------------------------------------------- configs */

    public static Response listConfigs(String token) {
        return request("GET", "/v1/configs", null, token);
    }

    public static Response getConfig(String token, String name) {
        return request("GET", "/v1/configs/" + encodePath(name), null, token);
    }

    public static Response putConfig(String token, String name, String contentJson) {
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.add("content", new com.google.gson.JsonParser().parse(contentJson));
        return request("PUT", "/v1/configs/" + encodePath(name), payload.toString(), token);
    }

    public static Response deleteConfig(String token, String name) {
        return request("DELETE", "/v1/configs/" + encodePath(name), null, token);
    }

    public static Response shareConfig(String token, String name) {
        return request("POST", "/v1/configs/" + encodePath(name) + "/share", "{}", token);
    }

    public static Response listCommunity(String token) {
        return request("GET", "/v1/community", null, token);
    }

    public static Response getCommunity(String token, String id) {
        return request("GET", "/v1/community/" + encodePath(id), null, token);
    }

    /** True when the certificate pin is populated. */
    public static boolean isConfigured() {
        return !CERT_SHA256.isEmpty();
    }
}
