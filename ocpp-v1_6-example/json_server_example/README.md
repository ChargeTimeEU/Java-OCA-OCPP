Json Server Example Spring Application
=============

An example spring application which is implementing a JSON server. 
Running on port 8887 and accepts the jsons provided in the documentation here (OCPP 1.6)
https://www.openchargealliance.org/downloads/

UT for the server implementation, as well as for a pretty simple authorization handler implementation is provided. 
For external a simple browser extention as simple web socket client can be used.

### Observing raw OCPP JSON messages

To receive the original JSON text on a `JSONServer` or `MultiProtocolJSONServer`, pass a
`JSONConfiguration` with a raw message listener to the server constructor.

```java
JSONConfiguration configuration = JSONConfiguration.get()
    .setRawMessageListener((identifier, direction, json) ->
        messageSink.accept(identifier, direction, json));
JSONServer server = new JSONServer(coreProfile, configuration);
```

Supply your own `messageSink` and server profile. The identifier is the WebSocket resource
descriptor. Messages are reported before incoming JSON is parsed and after outgoing JSON is
handed to the WebSocket transport. The callback is synchronous and can run on multiple
threads. Hand off any blocking storage work and bound the amount of data retained. Raw
messages can contain identifiers and other sensitive data. Apply your application's
redaction and retention rules before persisting them.
