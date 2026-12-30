package forge.web;

import com.google.gson.JsonObject;
import forge.web.accounts.Accounts;
import forge.web.accounts.Logins;
import forge.web.protocol.BrowserChannel;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

/** The login form and the account cookie (Forja-Mágica). */
public class LoginPagesTest {
    private final HttpClient http = HttpClient.newHttpClient();
    private volatile Logins.Who connectedAs;
    private volatile boolean connected;
    private Logins logins;
    private WebServer server;

    private String origin() {
        return "http://127.0.0.1:" + server.port();
    }

    @BeforeClass
    public void setUp() throws Exception {
        WebTestSupport.initModel();
        logins = new Logins(new Accounts(Files.createTempDirectory("forge-login-pages")));
        logins.accounts().create("Diogo", "segredo1", false);
        logins.accounts().create("Ana", "segredo2", false);
        server = new WebServer(new WebServer.Endpoint() {
            @Override public void connected(final BrowserChannel channel, final String clientId, final boolean local) {
                connected(channel, clientId, local, null);
            }
            @Override public void connected(final BrowserChannel channel, final String clientId, final boolean local, final Logins.Who who) {
                connectedAs = who;
                connected = true;
            }
            @Override public void disconnected(final BrowserChannel channel) { }
            @Override public void onMessage(final BrowserChannel channel, final JsonObject message) { }
        }, "secret", 0, logins);
    }

    @AfterClass
    public void tearDown() {
        server.close();
    }

    private HttpResponse<String> get(final String path, final String cookie) throws Exception {
        final HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(origin() + path));
        if (cookie != null) {
            b.header("Cookie", cookie);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(final String path, final String form, final String origin, final String cookie) throws Exception {
        final HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(origin() + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form));
        if (origin != null) {
            b.header("Origin", origin);
        }
        if (cookie != null) {
            b.header("Cookie", cookie);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Logs in and gives the cookie to send back, as name=value. */
    private String logIn(final String name, final String password) throws Exception {
        final HttpResponse<String> resp = post("/login", "name=" + name + "&password=" + password, origin(), null);
        Assert.assertEquals(resp.statusCode(), 303, "a right password did not log in");
        final String setCookie = resp.headers().firstValue("Set-Cookie").orElseThrow();
        Assert.assertTrue(setCookie.toLowerCase(java.util.Locale.ROOT).contains("httponly"), "scripts could read the login cookie");
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    // Fails if a browser without the link or a login is not led to the login form, or the form cannot be loaded without a login
    @Test
    public void strangerIsLedToTheLoginForm() throws Exception {
        final HttpResponse<String> start = get("/", null);
        Assert.assertEquals(start.statusCode(), 302);
        Assert.assertEquals(start.headers().firstValue("Location").orElse(""), "/login");
        final HttpResponse<String> form = get("/login", null);
        Assert.assertEquals(form.statusCode(), 200);
        Assert.assertTrue(form.body().contains("name=\"password\""), "the login form has no password field");
        Assert.assertFalse(form.body().contains("{{"), "the login form kept a blank to fill in");
        Assert.assertEquals(get("/icon-192.png", null).statusCode(), 200, "the login form's picture was refused");
        Assert.assertEquals(get("/js/app.js", null).statusCode(), 403, "the page's scripts were served without a login");
    }

    // Fails if a wrong password logs in, or the typed name is written into the page without escaping
    @Test
    public void wrongPasswordShowsTheFormAgain() throws Exception {
        final HttpResponse<String> resp = post("/login", "name=%3Cb%3EAna&password=errada", origin(), null);
        Assert.assertEquals(resp.statusCode(), 200);
        Assert.assertTrue(resp.headers().firstValue("Set-Cookie").isEmpty(), "a wrong password set a cookie");
        Assert.assertFalse(resp.body().contains("<b>Ana"), "the typed name was not escaped");
    }

    // Fails if a login does not let the browser load the page and open its socket as that account
    @Test
    public void loginLetsThePageIn() throws Exception {
        final String cookie = logIn("Ana", "segredo2");
        Assert.assertEquals(get("/", cookie).statusCode(), 200);
        connected = false;
        final WebSocket ws = http.newWebSocketBuilder().header("Origin", origin()).header("Cookie", cookie)
                .buildAsync(URI.create("ws://127.0.0.1:" + server.port() + "/ws?client=c1"), new WebSocket.Listener() { })
                .get(5, TimeUnit.SECONDS);
        WebHubTest.awaitTrue(() -> connected, "the logged-in socket never connected");
        Assert.assertNotNull(connectedAs, "the socket was not told whose login it is");
        Assert.assertEquals(connectedAs.account().name(), "Ana");
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "").get(5, TimeUnit.SECONDS);
    }

    // Fails if another site's page can log a browser in, which could slip a browser into the attacker's account
    @Test
    public void otherSitesCannotLogIn() throws Exception {
        Assert.assertEquals(post("/login", "name=Ana&password=segredo2", "http://evil.example", null).statusCode(), 403);
    }

    private HttpResponse<String> postThrough(final String forwardedFor, final String password) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(origin() + "/login")).header("Origin", origin())
                .header("X-Forwarded-For", forwardedFor).header("X-Forwarded-Proto", "https")
                .POST(HttpRequest.BodyPublishers.ofString("name=Ana&password=" + password)).build(), HttpResponse.BodyHandlers.ofString());
    }

    // Fails if a stranger's wrong passwords through a tunnel lock out the friends who come through the same tunnel, or a made-up address escapes the wait
    @Test
    public void guessingThroughATunnelSlowsOnlyTheGuesser() throws Exception {
        for (int i = 0; i < 5; i++) {
            // The proxy puts the real address last. Whatever comes before it was sent by the browser
            postThrough("198.51.100." + i + ", 203.0.113.9", "errada" + i);
        }
        Assert.assertEquals(postThrough("198.51.100.77, 203.0.113.9", "segredo2").statusCode(), 200, "the guesser got in with a made-up address");
        final HttpResponse<String> friend = postThrough("203.0.113.50", "segredo2");
        Assert.assertEquals(friend.statusCode(), 303, "a friend was locked out by someone else's guesses");
        Assert.assertTrue(friend.headers().firstValue("Set-Cookie").orElse("").contains("; Secure"), "the login could be sent without HTTPS");
        // One home has every IPv6 address under its first half
        for (int i = 0; i < 5; i++) {
            postThrough("2001:db8:1:2::" + (i + 1), "errada" + i);
        }
        Assert.assertEquals(postThrough("2001:db8:1:2:9:9:9:9", "segredo2").statusCode(), 200, "a guesser got in by changing its IPv6 address");
        Assert.assertEquals(postThrough("2001:db8:1:3::1", "segredo2").statusCode(), 303);
    }

    // Fails if logging out leaves the old cookie working
    @Test
    public void logoutEndsTheLogin() throws Exception {
        final String cookie = logIn("Diogo", "segredo1");
        final HttpResponse<String> out = post("/logout", "", origin(), cookie);
        Assert.assertEquals(out.statusCode(), 303);
        Assert.assertEquals(get("/", cookie).statusCode(), 302, "the cookie still worked after logging out");
    }

    // Fails if the link's token stops working once accounts exist, which would lock out the host's own browser
    @Test
    public void tokenStillWorks() throws Exception {
        Assert.assertEquals(get("/?token=secret", null).statusCode(), 200);
    }
}
