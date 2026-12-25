package app.liveinterpreter;

import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import javax.net.ssl.SSLException;
import org.json.JSONException;

/** Turns failures into something the user can act on. */
final class Errors {
    private Errors() {}

    static String text(Exception e) {
        if (e instanceof SocketTimeoutException) return "Your Worker took too long to answer. Speak again.";
        if (e instanceof UnknownHostException) return "No connection to your Worker. Check the internet connection.";
        if (e instanceof ConnectException || e instanceof SocketException) {
            return "The connection to your Worker broke off. Check the internet connection.";
        }
        if (e instanceof SSLException) return "Your Worker’s HTTPS certificate wasn’t accepted. Check the address.";
        if (e instanceof JSONException) return "The answer didn’t come from a Live Interpreter Worker. Check the address in Settings.";
        if (e instanceof InterruptedIOException) return "The request was stopped.";
        String message = e.getMessage();
        return message == null || message.isEmpty() ? "The connection to your Worker failed." : message;
    }
}
