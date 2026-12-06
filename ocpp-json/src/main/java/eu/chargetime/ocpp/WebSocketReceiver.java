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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class WebSocketReceiver implements Receiver {

  private static final Logger logger = LoggerFactory.getLogger(WebSocketReceiver.class);

  private RadioEvents handler;
  private final WebSocketReceiverEvents receiverEvents;
  private final String identifier;
  private final RawMessageListener rawMessageListener;

  public WebSocketReceiver(WebSocketReceiverEvents handler) {
    this(handler, null, null);
  }

  WebSocketReceiver(
      WebSocketReceiverEvents handler, String identifier, RawMessageListener rawMessageListener) {
    this.receiverEvents = handler;
    this.identifier = identifier;
    this.rawMessageListener = rawMessageListener;
  }

  @Override
  public void disconnect() {
    receiverEvents.close();
    handler.disconnected();
  }

  void relay(String message) {
    observe(RawMessageListener.Direction.INCOMING, message);
    handler.receivedMessage(message);
  }

  @Override
  public void send(Object message) {
    String text = message.toString();
    receiverEvents.relay(text);
    observe(RawMessageListener.Direction.OUTGOING, text);
  }

  private void observe(RawMessageListener.Direction direction, String message) {
    if (rawMessageListener != null) {
      try {
        rawMessageListener.onMessage(identifier, direction, message);
      } catch (RuntimeException ex) {
        logger.warn("Raw OCPP message listener failed ({})", ex.getClass().getSimpleName());
      }
    }
  }

  @Override
  public boolean isClosed() {
    return receiverEvents.isClosed();
  }

  @Override
  public void accept(RadioEvents events) {
    handler = events;
  }
}
