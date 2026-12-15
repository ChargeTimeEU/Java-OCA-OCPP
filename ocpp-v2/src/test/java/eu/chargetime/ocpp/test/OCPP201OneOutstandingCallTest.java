/*
 * ChargeTime.eu - Java-OCA-OCPP
 *
 * MIT License
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package eu.chargetime.ocpp.test;

import static eu.chargetime.ocpp.ProtocolVersion.OCPP2_0_1;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import eu.chargetime.ocpp.MultiProtocolJSONClient;
import eu.chargetime.ocpp.MultiProtocolJSONServer;
import eu.chargetime.ocpp.ServerEvents;
import eu.chargetime.ocpp.model.Confirmation;
import eu.chargetime.ocpp.model.SessionInformation;
import eu.chargetime.ocpp.v201.feature.function.ClientDataTransferFunction;
import eu.chargetime.ocpp.v201.feature.function.ServerDataTransferFunction;
import eu.chargetime.ocpp.v201.model.messages.DataTransferRequest;
import eu.chargetime.ocpp.v201.model.messages.DataTransferResponse;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.java_websocket.WebSocket;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.handshake.ServerHandshake;
import org.java_websocket.protocols.IProtocol;
import org.java_websocket.protocols.Protocol;
import org.java_websocket.server.WebSocketServer;
import org.junit.After;
import org.junit.Test;

/**
 * A sender SHALL NOT send a CALL while one of its CALLs is outstanding, that is not yet answered
 * and not timed out (OCPP-J 1.6 §4.1.1 says SHOULD NOT, OCPP 2.0.1 Part 4 §4.1.1 SHALL NOT).
 *
 * <p>The peer is a scripted responder. The messageId of each DataTransfer CALL says how it answers:
 * "hold-*" after a delay, "never-*" never, anything else at once. A CALL that arrives while a
 * "hold-*" or "never-*" CALL is unanswered is recorded as pipelined.
 */
public class OCPP201OneOutstandingCallTest {

  private static final long HOLD_MILLIS = 1000;
  private static final long WAIT_SECONDS = 10;

  private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
  private final List<AutoCloseable> cleanup = new ArrayList<>();

  @After
  public void teardown() throws Exception {
    Collections.reverse(cleanup);
    for (AutoCloseable c : cleanup) {
      c.close();
    }
    scheduler.shutdownNow();
  }

  // ---- charging station role: MultiProtocolJSONClient against a scripted CSMS ----

  @Test
  public void station_twoConcurrentSends_secondCallWaitsForFirstAnswer() throws Exception {
    ScriptedCsms csms = startScriptedCsms();
    MultiProtocolJSONClient station = connectStation(csms.port);

    CompletableFuture<Confirmation> first = stationSend(station, "hold-1");
    CompletableFuture<Confirmation> second = stationSend(station, "now-2");

    assertAnsweredWith(first, "hold-1");
    assertAnsweredWith(second, "now-2");
    assertThat(csms.responder.seen(), is(listOf("hold-1", "now-2")));
    assertThat(csms.responder.pipelined(), is(Collections.<String>emptyList()));
  }

  @Test
  public void station_sequentialSends_eachAnswered() throws Exception {
    ScriptedCsms csms = startScriptedCsms();
    MultiProtocolJSONClient station = connectStation(csms.port);

    assertAnsweredWith(stationSend(station, "hold-1"), "hold-1");
    assertAnsweredWith(stationSend(station, "now-2"), "now-2");
    assertAnsweredWith(stationSend(station, "now-3"), "now-3");
    assertThat(csms.responder.seen(), is(listOf("hold-1", "now-2", "now-3")));
    assertThat(csms.responder.pipelined(), is(Collections.<String>emptyList()));
  }

  @Test
  public void station_timedOutCall_releasesTheNextCall() throws Exception {
    ScriptedCsms csms = startScriptedCsms();
    MultiProtocolJSONClient station = connectStation(csms.port);

    CompletableFuture<Confirmation> first = stationSend(station, "never-1");
    CompletableFuture<Confirmation> second = stationSend(station, "now-2");

    // the application's response timeout for the first CALL
    Thread.sleep(500);
    assertThat(csms.responder.seen(), is(listOf("never-1")));
    first.completeExceptionally(new TimeoutException("response timeout"));

    assertAnsweredWith(second, "now-2");
    assertThat(csms.responder.seen(), is(listOf("never-1", "now-2")));
  }

  // ---- CSMS role: MultiProtocolJSONServer against a scripted charging station ----

  @Test
  public void csms_twoConcurrentSends_secondCallWaitsForFirstAnswer() throws Exception {
    Csms csms = startCsms();
    ScriptedStation station = connectScriptedStation(csms);

    CompletableFuture<Confirmation> first = csmsSend(csms, "hold-1");
    CompletableFuture<Confirmation> second = csmsSend(csms, "now-2");

    assertAnsweredWith(first, "hold-1");
    assertAnsweredWith(second, "now-2");
    assertThat(station.responder.seen(), is(listOf("hold-1", "now-2")));
    assertThat(station.responder.pipelined(), is(Collections.<String>emptyList()));
  }

  @Test
  public void csms_timedOutCall_releasesTheNextCall() throws Exception {
    Csms csms = startCsms();
    ScriptedStation station = connectScriptedStation(csms);

    CompletableFuture<Confirmation> first = csmsSend(csms, "never-1");
    CompletableFuture<Confirmation> second = csmsSend(csms, "now-2");

    Thread.sleep(500);
    assertThat(station.responder.seen(), is(listOf("never-1")));
    first.completeExceptionally(new TimeoutException("response timeout"));

    assertAnsweredWith(second, "now-2");
    assertThat(station.responder.seen(), is(listOf("never-1", "now-2")));
  }

  // ---- helpers ----

  private static List<String> listOf(String... items) {
    List<String> list = new ArrayList<>();
    Collections.addAll(list, items);
    return list;
  }

  private static DataTransferRequest dataTransfer(String messageId) {
    return new DataTransferRequest("ocpp-test").withMessageId(messageId);
  }

  private static void assertAnsweredWith(CompletableFuture<Confirmation> future, String messageId)
      throws Exception {
    Confirmation confirmation = future.get(WAIT_SECONDS, TimeUnit.SECONDS);
    assertThat(String.valueOf(((DataTransferResponse) confirmation).getData()), is(messageId));
  }

  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }

  private static Draft_6455 ocpp201Draft() {
    return new Draft_6455(
        Collections.emptyList(),
        Collections.<IProtocol>singletonList(new Protocol(OCPP2_0_1.getSubProtocolName())));
  }

  private ScriptedCsms startScriptedCsms() throws Exception {
    ScriptedCsms csms = new ScriptedCsms(freePort());
    csms.setReuseAddr(true);
    csms.start();
    cleanup.add(() -> csms.stop(1000));
    if (!csms.started.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
      throw new IllegalStateException("scripted CSMS did not start");
    }
    return csms;
  }

  private MultiProtocolJSONClient connectStation(int port) {
    MultiProtocolJSONClient station =
        new MultiProtocolJSONClient(Collections.singletonList(OCPP2_0_1), "CS1");
    station.addFunction(OCPP2_0_1, new ClientDataTransferFunction(request -> null));
    station.connect("ws://localhost:" + port, null);
    cleanup.add(station::disconnect);
    return station;
  }

  private static CompletableFuture<Confirmation> stationSend(
      MultiProtocolJSONClient station, String messageId) throws Exception {
    return station.send(dataTransfer(messageId)).toCompletableFuture();
  }

  private Csms startCsms() throws Exception {
    Csms csms = new Csms();
    csms.server.addFunction(OCPP2_0_1, new ServerDataTransferFunction((session, request) -> null));
    csms.server.open("localhost", freePort(), csms);
    cleanup.add(csms.server::close);
    return csms;
  }

  private ScriptedStation connectScriptedStation(Csms csms) throws Exception {
    ScriptedStation station =
        new ScriptedStation(new URI("ws://localhost:" + csms.server.getPort() + "/CS1"));
    if (!station.connectBlocking(WAIT_SECONDS, TimeUnit.SECONDS)) {
      throw new IllegalStateException("scripted station did not connect");
    }
    cleanup.add(station::closeBlocking);
    if (!csms.sessionOpened.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
      throw new IllegalStateException("no session on the CSMS");
    }
    return station;
  }

  private static CompletableFuture<Confirmation> csmsSend(Csms csms, String messageId)
      throws Exception {
    return csms.server.send(csms.session, dataTransfer(messageId)).toCompletableFuture();
  }

  /** Answers DataTransfer CALLs as their messageId says and records the order they came in. */
  private final class Responder {
    private final List<String> seen = new ArrayList<>();
    private final List<String> pipelined = new ArrayList<>();
    private final Set<String> unanswered = new HashSet<>();

    synchronized List<String> seen() {
      return new ArrayList<>(seen);
    }

    synchronized List<String> pipelined() {
      return new ArrayList<>(pipelined);
    }

    synchronized void onMessage(WebSocket conn, String text) {
      JsonArray message = JsonParser.parseString(text).getAsJsonArray();
      if (message.get(0).getAsInt() != 2) {
        return;
      }
      String id = message.get(1).getAsString();
      JsonObject payload = message.get(3).getAsJsonObject();
      String step = payload.has("messageId") ? payload.get("messageId").getAsString() : "";
      if (!unanswered.isEmpty()) {
        pipelined.add(step);
      }
      seen.add(step);
      if (step.startsWith("hold")) {
        unanswered.add(id);
        scheduler.schedule(() -> answer(conn, id, step), HOLD_MILLIS, TimeUnit.MILLISECONDS);
      } else if (step.startsWith("never")) {
        unanswered.add(id);
      } else {
        answer(conn, id, step);
      }
    }

    private synchronized void answer(WebSocket conn, String id, String data) {
      unanswered.remove(id);
      conn.send("[3,\"" + id + "\",{\"status\":\"Accepted\",\"data\":\"" + data + "\"}]");
    }
  }

  private final class ScriptedCsms extends WebSocketServer {
    final Responder responder = new Responder();
    final CountDownLatch started = new CountDownLatch(1);
    final int port;

    ScriptedCsms(int port) {
      super(new InetSocketAddress("localhost", port), Collections.singletonList(ocpp201Draft()));
      this.port = port;
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {}

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {}

    @Override
    public void onMessage(WebSocket conn, String message) {
      responder.onMessage(conn, message);
    }

    @Override
    public void onError(WebSocket conn, Exception ex) {}

    @Override
    public void onStart() {
      started.countDown();
    }
  }

  private final class ScriptedStation extends WebSocketClient {
    final Responder responder = new Responder();

    ScriptedStation(URI uri) {
      super(uri, ocpp201Draft());
    }

    @Override
    public void onOpen(ServerHandshake handshake) {}

    @Override
    public void onMessage(String message) {
      responder.onMessage(getConnection(), message);
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {}

    @Override
    public void onError(Exception ex) {}
  }

  private static final class Csms implements ServerEvents {
    final MultiProtocolJSONServer server =
        new MultiProtocolJSONServer(Collections.singletonList(OCPP2_0_1));
    final CountDownLatch sessionOpened = new CountDownLatch(1);
    volatile UUID session;

    @Override
    public void authenticateSession(
        SessionInformation information, String username, byte[] password) {}

    @Override
    public void newSession(UUID sessionIndex, SessionInformation information) {
      session = sessionIndex;
      sessionOpened.countDown();
    }

    @Override
    public void lostSession(UUID sessionIndex) {}
  }
}
