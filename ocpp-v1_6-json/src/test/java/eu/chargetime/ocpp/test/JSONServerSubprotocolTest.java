package eu.chargetime.ocpp.test;

import static org.hamcrest.CoreMatchers.*;
import static org.hamcrest.MatcherAssert.assertThat;

import eu.chargetime.ocpp.JSONConfiguration;
import eu.chargetime.ocpp.JSONServer;
import eu.chargetime.ocpp.ServerEvents;
import eu.chargetime.ocpp.feature.profile.ServerCoreEventHandler;
import eu.chargetime.ocpp.feature.profile.ServerCoreProfile;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

/*
ChargeTime.eu - Java-OCA-OCPP

MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/

/** The 1.6 server upgrades a connection only when the client offers the ocpp1.6 subprotocol. */
@RunWith(MockitoJUnitRunner.class)
public class JSONServerSubprotocolTest {
  private static final String HOST = "127.0.0.1";

  @Mock private ServerCoreEventHandler coreEventHandler;
  @Mock private ServerEvents serverEvents;

  private JSONServer server;
  private int port;

  @Before
  public void setup() throws Exception {
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    server = new JSONServer(new ServerCoreProfile(coreEventHandler), JSONConfiguration.get());
    server.open(HOST, port, serverEvents);
  }

  @After
  public void teardown() {
    server.close();
  }

  @Test
  public void handshake_ocpp16_isUpgradedWithOcpp16() throws Exception {
    // When
    Response response = handshake("ocpp1.6");

    // Then
    assertThat(response.status, equalTo(101));
    assertThat(response.headers.get("sec-websocket-protocol"), equalTo("ocpp1.6"));
  }

  @Test
  public void handshake_unknownSubprotocolThenOcpp16_isUpgradedWithOcpp16() throws Exception {
    // When
    Response response = handshake("unknown, ocpp1.6");

    // Then
    assertThat(response.status, equalTo(101));
    assertThat(response.headers.get("sec-websocket-protocol"), equalTo("ocpp1.6"));
  }

  @Test
  public void handshake_noSubprotocol_isNotUpgraded() throws Exception {
    // When
    Response response = handshake(null);

    // Then
    assertThat(response.status, not(equalTo(101)));
  }

  @Test
  public void handshake_unknownSubprotocol_isNotUpgraded() throws Exception {
    // When
    Response response = handshake("unknown");

    // Then
    assertThat(response.status, not(equalTo(101)));
  }

  @Test
  public void handshake_otherOcppVersion_isNotUpgraded() throws Exception {
    // When
    Response response = handshake("ocpp2.0.1");

    // Then
    assertThat(response.status, not(equalTo(101)));
  }

  private static class Response {
    int status;
    final Map<String, String> headers = new HashMap<>();
  }

  private Response handshake(String subprotocol) throws Exception {
    try (Socket socket = connect()) {
      socket.setSoTimeout(5000);
      StringBuilder request = new StringBuilder();
      request.append("GET /charger HTTP/1.1\r\n");
      request.append("Host: ").append(HOST).append(':').append(port).append("\r\n");
      request.append("Upgrade: websocket\r\n");
      request.append("Connection: Upgrade\r\n");
      request.append("Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n");
      request.append("Sec-WebSocket-Version: 13\r\n");
      if (subprotocol != null) {
        request.append("Sec-WebSocket-Protocol: ").append(subprotocol).append("\r\n");
      }
      request.append("\r\n");
      OutputStream out = socket.getOutputStream();
      out.write(request.toString().getBytes(StandardCharsets.US_ASCII));
      out.flush();

      BufferedReader in =
          new BufferedReader(
              new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
      Response response = new Response();
      String statusLine = in.readLine();
      assertThat(statusLine, notNullValue());
      response.status = Integer.parseInt(statusLine.split(" ")[1]);
      for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
        int colon = line.indexOf(':');
        response.headers.put(
            line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
            line.substring(colon + 1).trim());
      }
      return response;
    }
  }

  private Socket connect() throws Exception {
    for (int attempt = 0; ; attempt++) {
      try {
        return new Socket(HOST, port);
      } catch (ConnectException e) {
        if (attempt >= 50) {
          throw e;
        }
        Thread.sleep(100);
      }
    }
  }
}
