package eu.chargetime.ocpp;
/*
   ChargeTime.eu - Java-OCA-OCPP

   MIT License

   Copyright (C) 2016-2018 Thomas Volden <tv@chargetime.eu>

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

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.Test;
import org.mockito.InOrder;

public class WebSocketReceiverRawMessageTest {
  private static final String IDENTIFIER = "/station-1";
  private static final String CALL = "[2, \"message-1\", \"Heartbeat\", {}]";
  private static final String RESULT = "[3,\"message-1\",{\"currentTime\":\"2026-01-01T00:00:00Z\"}]";
  private static final String ERROR = "[4,\"message-1\",\"InternalError\",\"Unavailable\",{}]";

  @Test
  public void observesOriginalJsonInBothDirections() {
    WebSocketReceiverEvents transport = mock(WebSocketReceiverEvents.class);
    RawMessageListener listener = mock(RawMessageListener.class);
    RadioEvents events = mock(RadioEvents.class);
    WebSocketReceiver receiver = new WebSocketReceiver(transport, IDENTIFIER, listener);
    receiver.accept(events);

    receiver.relay(CALL);
    receiver.send(RESULT);
    receiver.send(ERROR);

    InOrder order = inOrder(transport, listener, events);
    order.verify(listener).onMessage(IDENTIFIER, RawMessageListener.Direction.INCOMING, CALL);
    order.verify(events).receivedMessage(CALL);
    order.verify(transport).relay(RESULT);
    order.verify(listener).onMessage(IDENTIFIER, RawMessageListener.Direction.OUTGOING, RESULT);
    order.verify(transport).relay(ERROR);
    order.verify(listener).onMessage(IDENTIFIER, RawMessageListener.Direction.OUTGOING, ERROR);
  }

  @Test
  public void listenerFailureDoesNotInterruptTheExchange() {
    WebSocketReceiverEvents transport = mock(WebSocketReceiverEvents.class);
    RadioEvents events = mock(RadioEvents.class);
    WebSocketReceiver receiver = new WebSocketReceiver(transport, IDENTIFIER,
        (identifier, direction, message) -> { throw new IllegalStateException(); });
    receiver.accept(events);

    receiver.relay(CALL);
    receiver.send(RESULT);

    verify(events).receivedMessage(CALL);
    verify(transport).relay(RESULT);
  }

  @Test(expected = IllegalStateException.class)
  public void doesNotReportAnUnsentMessage() {
    WebSocketReceiverEvents transport = mock(WebSocketReceiverEvents.class);
    RawMessageListener listener = mock(RawMessageListener.class);
    doThrow(new IllegalStateException()).when(transport).relay(RESULT);
    WebSocketReceiver receiver = new WebSocketReceiver(transport, IDENTIFIER, listener);

    try {
      receiver.send(RESULT);
    } finally {
      verifyNoInteractions(listener);
    }
  }
}
