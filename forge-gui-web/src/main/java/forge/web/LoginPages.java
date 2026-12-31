package forge.web;

import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.web.accounts.Accounts.Account;
import forge.web.accounts.Logins;
import forge.web.accounts.Logins.Who;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.handler.codec.http.cookie.Cookie;
import io.netty.handler.codec.http.cookie.CookieHeaderNames;
import io.netty.handler.codec.http.cookie.DefaultCookie;
import io.netty.handler.codec.http.cookie.ServerCookieDecoder;
import io.netty.handler.codec.http.cookie.ServerCookieEncoder;
import io.netty.util.concurrent.DefaultThreadFactory;
import org.apache.commons.text.StringEscapeUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The login and logout addresses (Forja-Mágica). They are answered before the page's token is checked, because a friend with an
 * account has no token. The login form is plain HTML that posts its fields, so it works before any of the page's scripts are let in.
 */
final class LoginPages implements IHasForgeLog {
    static final String COOKIE = "forge_login";
    static final String LOGIN = "/login";
    static final String LOGOUT = "/logout";
    /** The picture on the login page, which a browser that is not logged in may load. */
    static final String ICON = "/icon-192.png";

    private static final int BUSY_SECONDS = 10;
    /**
     * Checks passwords one at a time, away from the threads that carry the games, because a check is slow on purpose. One at a time also
     * means that guesses sent all at once are counted before the next is checked. Past the queue's end a login is turned away.
     */
    private static final ThreadPoolExecutor PASSWORD_CHECKS = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(20),
            new DefaultThreadFactory("PasswordChecks", true));

    private LoginPages() {
    }

    static boolean answers(final String path) {
        return LOGIN.equals(path) || LOGOUT.equals(path);
    }

    /** The login a request's cookie holds, or null. */
    static Who who(final FullHttpRequest req, final Logins logins) {
        final String header = req.headers().get(HttpHeaderNames.COOKIE);
        if (header == null) {
            return null;
        }
        for (final Cookie c : ServerCookieDecoder.STRICT.decode(header)) {
            if (COOKIE.equals(c.name())) {
                final Account account = logins.account(c.value());
                if (account != null) {
                    return new Who(account, c.value());
                }
            }
        }
        return null;
    }

    /** Answers /login or /logout. sameOrigin says the request came from this server's own page, or named no page at all. */
    static void answer(final ChannelHandlerContext ctx, final FullHttpRequest req, final Logins logins, final boolean sameOrigin) throws IOException {
        final String path = new QueryStringDecoder(req.uri()).path();
        final boolean post = HttpMethod.POST.equals(req.method());
        if (post && !sameOrigin) {
            // Another site's page may not log a browser in or out of this one
            WebServer.respond(ctx, HttpResponseStatus.FORBIDDEN, new byte[0], "text/plain");
            return;
        }
        if (LOGOUT.equals(path)) {
            if (!post) {
                WebServer.redirect(ctx, LOGIN);
                return;
            }
            final Who who = who(req, logins);
            if (who != null) {
                logins.logOut(who.key());
                netLog.info("{} logged out.", who.account().name());
            }
            redirectWithCookie(ctx, LOGIN, "", 0, WebServer.secure(req));
            return;
        }
        if (!post) {
            page(ctx, "", "");
            return;
        }
        final QueryStringDecoder form = new QueryStringDecoder("?" + req.content().toString(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        final String name = field(form, "name");
        final String password = field(form, "password");
        final String address = WebServer.clientAddress(ctx, req);
        final long wait = logins.waitMillis(address);
        if (wait > 0) {
            page(ctx, name, Localizer.getInstance().getMessage("lblWebLoginWait", (wait + 999) / 1000));
            return;
        }
        final boolean secure = WebServer.secure(req);
        try {
            PASSWORD_CHECKS.execute(() -> check(ctx, logins, address, name, password, secure));
        } catch (final RejectedExecutionException e) {
            // More people are guessing than the server checks. The players' own sockets are not held up by it
            page(ctx, name, Localizer.getInstance().getMessage("lblWebLoginWait", BUSY_SECONDS));
        }
    }

    /** Checks a password and answers. The answer returns to the connection's own thread by itself. */
    private static void check(final ChannelHandlerContext ctx, final Logins logins, final String address, final String name, final String password, final boolean secure) {
        try {
            final String key = logins.logIn(address, name, password);
            if (key == null) {
                final long wait = logins.waitMillis(address);
                page(ctx, name, wait > 0 ? Localizer.getInstance().getMessage("lblWebLoginWait", (wait + 999) / 1000)
                        : Localizer.getInstance().getMessage("lblWebLoginWrong"));
                return;
            }
            netLog.info("{} logged in from {}.", logins.account(key).name(), address);
            redirectWithCookie(ctx, "/", key, TimeUnit.MILLISECONDS.toSeconds(Logins.LIFETIME_MILLIS), secure);
        } catch (final IOException | RuntimeException e) {
            netLog.warn(e, "Could not answer a login");
            WebServer.respond(ctx, HttpResponseStatus.INTERNAL_SERVER_ERROR, new byte[0], "text/plain");
        }
    }

    private static String field(final QueryStringDecoder form, final String name) {
        final List<String> values = form.parameters().get(name);
        return values == null || values.isEmpty() ? "" : values.get(0);
    }

    /** The login form, with the name typed last and an error line. */
    private static void page(final ChannelHandlerContext ctx, final String name, final String error) throws IOException {
        final byte[] template = PageBundle.readResource("login.html");
        if (template == null) {
            WebServer.notFound(ctx);
            return;
        }
        final Localizer text = Localizer.getInstance();
        final String html = new String(template, StandardCharsets.UTF_8)
                .replace("{{lang}}", html(text.getMessage("lblWebLoginLang")))
                .replace("{{title}}", html(text.getMessage("lblWebLoginTitle")))
                .replace("{{nameLabel}}", html(text.getMessage("lblWebLoginName")))
                .replace("{{passwordLabel}}", html(text.getMessage("lblWebLoginPassword")))
                .replace("{{submit}}", html(text.getMessage("lblWebLoginSubmit")))
                .replace("{{hint}}", html(text.getMessage("lblWebLoginHint")))
                .replace("{{error}}", html(error))
                .replace("{{name}}", html(name));
        final FullHttpResponse resp = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK,
                Unpooled.wrappedBuffer(html.getBytes(StandardCharsets.UTF_8)));
        resp.headers()
                .set(HttpHeaderNames.CONTENT_TYPE, "text/html; charset=utf-8")
                .set(HttpHeaderNames.CACHE_CONTROL, "no-store")
                // The form may not be shown inside another site's page, where that page could watch what is typed
                .set("X-Frame-Options", "DENY")
                .set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; img-src 'self'; form-action 'self'; frame-ancestors 'none'")
                .setInt(HttpHeaderNames.CONTENT_LENGTH, resp.content().readableBytes());
        WebServer.send(ctx, resp);
    }

    private static String html(final String s) {
        return StringEscapeUtils.escapeHtml4(s == null ? "" : s);
    }

    private static void redirectWithCookie(final ChannelHandlerContext ctx, final String location, final String key, final long maxAge, final boolean secure) {
        final FullHttpResponse resp = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.SEE_OTHER);
        final DefaultCookie cookie = new DefaultCookie(COOKIE, key);
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        cookie.setSecure(secure);
        // Lax, so a friend who opens the link from a chat app is still logged in. Every change is made over the socket, whose origin is checked
        cookie.setSameSite(CookieHeaderNames.SameSite.Lax);
        cookie.setMaxAge(maxAge);
        resp.headers()
                .set(HttpHeaderNames.LOCATION, location)
                .set(HttpHeaderNames.SET_COOKIE, ServerCookieEncoder.STRICT.encode(cookie))
                .set(HttpHeaderNames.CACHE_CONTROL, "no-store")
                .setInt(HttpHeaderNames.CONTENT_LENGTH, 0);
        WebServer.send(ctx, resp);
    }
}
