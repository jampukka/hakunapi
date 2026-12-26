# hakunapi-dispatcher-jakarta

The API of a Hakunapi service as one plain `HttpServlet`, without JAX-RS (Jersey, HK2). It serves what
`hakunapi-simple-servlet-jakarta` does, with less work for each request, and either can be used:

| | JAX-RS | This module |
| --- | --- | --- |
| webapp | `hakunapi-simple-webapp-jakarta` (`features.war`) | `hakunapi-dispatcher-webapp-jakarta` (`features-dispatcher.war`) |
| in an application | `*Impl` classes in a `ResourceConfig` | `DispatcherServlet` |

Both read the same configuration file. An `Accept-Language`, `If-None-Match` or `If-Match` that does not parse is ignored
here (JAX-RS: 500). `Vary` has every request header that the response was negotiated by, also in a 304 (JAX-RS: only
`Accept-Encoding` for what is not items, and no `Accept` for the items of a collection with an `ETag` in a service with
languages). Other differences in what they answer: a method other than `GET`, `HEAD` and `OPTIONS` gets a 405
(JAX-RS: 500), and `/`, `/collections` and `/api` answer `Accept: */*` always with HTML when the service has it (JAX-RS: HTML or JSON, by the order the JVM happens to give the methods of a class in).

## In an application

```java
SimpleFeatureServiceConfig service = ...; // with its API extensions
Tomcat.addServlet(context, "hakunapi", new DispatcherServlet(new DispatcherConfig(service)
        .addFilter(new Cors())));
context.addServletMappingDecoded("/ogcapi/*", "hakunapi");
```

- **`ExchangeFilter`**: sees every request whose path is known, and every response before its headers are sent. It can
  set headers, change what the client accepts, and replace the entity that is written. `Cors` is one. A servlet `Filter`
  works too.
- **`ResponseEncoder`**: gzip unless another is given (`ZstdEncoder` of `hakunapi-encoding-zstd-jakarta`), null for none.
- **`setBufferSize`**: a response that fits is sent with a `Content-Length`.
- A webapp can extend `DispatcherServlet` and override `createConfig` instead.

## Extensions

An `ApiExtension` that serves paths implements `RouteProvider`: `getRoutes` gives a `Route` for each path, whose handler
writes the response through `Exchange` and `Dispatcher`. The OpenAPI document has the paths of
`ApiExtension.getApiPaths` that have a route. `getOperations` and `getInjectables` are only for JAX-RS. An extension
whose collections have items that are not features implements `ItemsProvider`. OGC API - Tiles and Records do all this.

## Failures

A response that fails before anything has been sent becomes an error. After that the servlet throws, and the container
cuts the connection, so that the client does not take a part for the whole.
