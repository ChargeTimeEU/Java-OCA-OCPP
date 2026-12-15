package eu.chargetime.ocpp.test;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.Mockito.*;

import eu.chargetime.ocpp.*;
import eu.chargetime.ocpp.feature.Feature;
import eu.chargetime.ocpp.model.Confirmation;
import eu.chargetime.ocpp.model.Request;
import eu.chargetime.ocpp.model.RequestWithId;
import eu.chargetime.ocpp.model.TestRequest;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

/*
ChargeTime.eu - Java-OCA-OCPP
Copyright (C) 2015-2016 Thomas Volden <tv@chargetime.eu>

MIT License

Copyright (C) 2016-2018 Thomas Volden
Copyright (C) 2022 Emil Melar <emil@iconsultable.no>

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

@RunWith(MockitoJUnitRunner.class)
public class SessionTest {
  private Session session;

  private CommunicatorEvents eventHandler;

  @Mock private Communicator communicator;
  @Mock private Queue queue;
  @Mock private SessionEvents sessionEvents;
  @Mock private Feature feature;
  @Mock private FeatureRepository featureRepository;
  @Mock private PromiseFulfiller fulfiller;

  @Before
  public void setup() {
    when(featureRepository.findFeature(any())).thenReturn(Optional.of(feature));
    when(feature.getConfirmationType()).thenAnswer(invocation -> Confirmation.class);
    session = new Session(communicator, queue, fulfiller, featureRepository);
    doAnswer(invocation -> eventHandler = invocation.getArgument(1, CommunicatorEvents.class))
        .when(communicator)
        .connect(any(), any());
    session.open(null, sessionEvents);
  }

  @Test
  public void storeRequest_getUniqueIdReturnedFromQueue() {
    // Given
    String someId = "test id";
    when(queue.store(any())).thenReturn(someId);

    // When
    String id = session.storeRequest(null);

    // Then
    assertThat(id, equalTo(someId));
  }

  @Test
  public void sendRequest_sendRequestToCommunicator() {
    // Given
    String someAction = "Test action";
    Request someRequest =
        new RequestWithId() {
          @Override
          public boolean transactionRelated() {
            return false;
          }

          @Override
          public boolean validate() {
            return false;
          }
        };

    // When
    session.sendRequest(someAction, someRequest, null);

    // Then
    // TODO uniqueid should not be nullable
    verify(communicator, times(1))
        .sendCall(nullable(String.class), eq(someAction), eq(someRequest));
  }

  @Test
  public void sendRequest_someUniqueId_sendsUniqueIdToCommunicator() {
    // Given
    String someUniqueId = "test id";

    // When
    session.sendRequest(null, null, someUniqueId);

    // Then
    // TODO uuid and request should not be nullable
    verify(communicator, times(1))
        .sendCall(eq(someUniqueId), nullable(String.class), nullable(Request.class));
  }

  @Test
  public void sendConfirmation_sendsConfirmationToCommunicator() {
    // Given
    Confirmation conf =
        new Confirmation() {
          @Override
          public boolean validate() {
            return false;
          }
        };
    String someUniqueId = "Some id";
    String action = "Some action";

    // When
    session.sendConfirmation(someUniqueId, action, conf);

    // Then
    verify(communicator, times(1)).sendCallResult(eq(someUniqueId), eq(action), eq(conf));
  }

  @Test
  public void open_connectsViaCommunicator() {
    // Given
    String someUri = "localhost";

    // When
    session.open(someUri, null);

    // Then
    verify(communicator, times(1)).connect(eq(someUri), any());
  }

  @Test
  public void onCall_unhandledCallback_callSendCallError() throws Exception {
    // Given
    String someId = "Some id";
    doAnswer(
            invocation -> {
              CompletableFuture<Confirmation> future = invocation.getArgument(0);
              future.complete(null);
              return null;
            })
        .when(fulfiller)
        .fulfill(any(), any(), any());
    when(communicator.unpackPayload(any(), any())).thenReturn(new TestRequest());

    // When
    eventHandler.onCall(someId, null, null);

    // then
    // TODO action should not be nullable
    verify(communicator, times(1))
        .sendCallError(eq(someId), nullable(String.class), anyString(), anyString());
  }

  @Test
  public void onCall_handledCallback_callSendCallResult() throws Exception {
    // Given
    String someId = "Some id";
    Confirmation aConfirmation =
        new Confirmation() {
          @Override
          public boolean validate() {
            return false;
          }
        };

    doAnswer(
            invocation -> {
              CompletableFuture<Confirmation> future = invocation.getArgument(0);
              future.complete(aConfirmation);
              return null;
            })
        .when(fulfiller)
        .fulfill(any(), any(), any());
    when(communicator.unpackPayload(any(), any())).thenReturn(new TestRequest());

    // When
    eventHandler.onCall(someId, null, null);

    // then
    // TODO action should not be nullable
    verify(communicator, times(1))
        .sendCallResult(anyString(), nullable(String.class), eq(aConfirmation));
  }

  @Test
  public void onCall_callbackThrowsException_callSendCallResult() throws Exception {
    // Given
    String someId = "Some id";
    doAnswer(
            invocation ->
                invocation
                    .getArgument(0, CompletableFuture.class)
                    .completeExceptionally(new Exception()))
        .when(fulfiller)
        .fulfill(any(), any(), any());
    when(communicator.unpackPayload(any(), any())).thenReturn(new TestRequest());

    // When
    eventHandler.onCall(someId, null, null);

    // then
    // TODO uniqueid should not be nullable
    verify(communicator, times(1))
        .sendCallError(eq(someId), nullable(String.class), anyString(), anyString());
  }

  @Test
  public void close_disconnects() {
    // When
    session.close();

    // Then
    verify(communicator, times(1)).disconnect();
  }

  @Test
  public void onCall_unknownAction_callSendCallError() {
    // Given
    String someId = "Some id";
    when(featureRepository.findFeature(any())).thenReturn(Optional.empty());

    // When
    eventHandler.onCall(someId, null, null);

    // Then
    // TODO uniqueid should not be nullable
    verify(communicator, times(1))
        .sendCallError(eq(someId), nullable(String.class), anyString(), anyString());
  }

  // A session sends a CALL only once the previous one is no longer outstanding (OCPP-J 1.6 §4.1.1,
  // OCPP 2.0.1 Part 4 §4.1.1).

  @Test
  public void sendRequest_whileCallOutstanding_secondCallWaits() {
    session.sendRequest("action", null, "first");
    session.sendRequest("action", null, "second");

    verify(communicator, times(1)).sendCall(eq("first"), anyString(), nullable(Request.class));
    verify(communicator, never()).sendCall(eq("second"), anyString(), nullable(Request.class));
  }

  @Test
  public void sendRequest_previousCallRemoved_sendsNextCall() {
    session.sendRequest("action", null, "first");
    session.removeRequest("first");
    session.sendRequest("action", null, "second");

    InOrder inOrder = inOrder(communicator);
    inOrder.verify(communicator).sendCall(eq("first"), anyString(), nullable(Request.class));
    inOrder.verify(communicator).sendCall(eq("second"), anyString(), nullable(Request.class));
  }

  @Test
  public void removeRequest_outstandingCall_sendsWaitingCall() {
    session.sendRequest("action", null, "first");
    session.sendRequest("action", null, "second");

    // the promise of the first completed, for instance by the application's response timeout
    session.removeRequest("first");

    verify(communicator, times(1)).sendCall(eq("second"), anyString(), nullable(Request.class));
  }

  @Test
  public void removeRequest_waitingCall_isNeverSent() {
    session.sendRequest("action", null, "first");
    session.sendRequest("action", null, "second");
    session.sendRequest("action", null, "third");

    session.removeRequest("second");
    verify(communicator, never()).sendCall(eq("third"), anyString(), nullable(Request.class));
    session.removeRequest("first");

    verify(communicator, never()).sendCall(eq("second"), anyString(), nullable(Request.class));
    verify(communicator, times(1)).sendCall(eq("third"), anyString(), nullable(Request.class));
  }

  @Test
  public void onCallResult_outstandingCall_sendsWaitingCall() {
    session.sendRequest("action", null, "first");
    session.sendRequest("action", null, "second");

    eventHandler.onCallResult("first", "action", null);

    verify(communicator, times(1)).sendCall(eq("second"), anyString(), nullable(Request.class));
  }

  @Test
  public void onCallResult_otherId_keepsCallOutstanding() {
    session.sendRequest("action", null, "first");
    session.sendRequest("action", null, "second");

    // a late answer to a CALL that is no longer outstanding
    eventHandler.onCallResult("earlier", "action", null);

    verify(communicator, never()).sendCall(eq("second"), anyString(), nullable(Request.class));
  }

  @Test
  public void onError_outstandingCall_sendsWaitingCall() {
    session.sendRequest("action", null, "first");
    session.sendRequest("action", null, "second");

    eventHandler.onError("first", "GenericError", "", null);

    verify(communicator, times(1)).sendCall(eq("second"), anyString(), nullable(Request.class));
  }

  @Test
  public void onDisconnected_outstandingCall_sendsWaitingCall() {
    session.sendRequest("action", null, "first");
    session.sendRequest("action", null, "second");

    eventHandler.onDisconnected();

    verify(communicator, times(1)).sendCall(eq("second"), anyString(), nullable(Request.class));
  }

  @Test
  public void sendRequest_sendFailsSynchronously_sendsWaitingCallsInOrder() {
    session.sendRequest("action", null, "first");
    session.sendRequest("action", null, "second");
    session.sendRequest("action", null, "third");
    // not connected: each CALL fails while it is being sent
    doAnswer(
            invocation -> {
              eventHandler.onError(invocation.getArgument(0), "Not connected", "", null);
              return null;
            })
        .when(communicator)
        .sendCall(anyString(), anyString(), nullable(Request.class));

    session.removeRequest("first");

    InOrder inOrder = inOrder(communicator);
    inOrder.verify(communicator).sendCall(eq("second"), anyString(), nullable(Request.class));
    inOrder.verify(communicator).sendCall(eq("third"), anyString(), nullable(Request.class));
  }
}
