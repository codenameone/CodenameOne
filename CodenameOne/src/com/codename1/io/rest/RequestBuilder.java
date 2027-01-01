/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */
package com.codename1.io.rest;

import com.codename1.compat.java.util.Objects;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.RequestAuthorizer;
import com.codename1.io.Data;
import com.codename1.io.JSONParser;
import com.codename1.io.Log;
import com.codename1.io.NetworkEvent;
import com.codename1.io.Util;
import com.codename1.io.gzip.GZConnectionRequest;
import com.codename1.properties.PropertyBusinessObject;
import com.codename1.ui.CN;
import com.codename1.ui.events.ActionListener;
import com.codename1.util.Base64;
import com.codename1.util.Callback;
import com.codename1.util.FailureCallback;
import com.codename1.util.OnComplete;
import com.codename1.util.StringUtil;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// This class is used to build, invoke the http request and to get the http
/// response
public class RequestBuilder {

    private String method;

    private String url;

    private Map<String, Object> queryParams = new HashMap();


    private Map<String, String> headers = new HashMap();

    private Map<String, String> pathParams = new HashMap();

    private Integer timeout;
    private Integer readTimeout;

    private Boolean cookiesEnabled;

    private Data body;

    private String contentType;

    private ErrorCodeHandler<byte[]> byteArrayErrorCallback;
    private ErrorCodeHandler<Map> jsonErrorCallback;
    private ErrorCodeHandler<String> stringErrorCallback;

    /// Whether a redirect may be followed, or NULL when the caller has not said.
    ///
    /// Three states rather than two: unspecified has to leave ConnectionRequest's global default
    /// alone, and only an explicit call may override it -- in either direction.
    private Boolean followRedirects;
    private ErrorCodeHandler<PropertyBusinessObject> propertyErrorCallback;
    private Class errorHandlerPropertyType;
    //private ActionListener<NetworkEvent> errorCallback;
    private ArrayList<ActionListener<NetworkEvent>> errorCallbacks = new ArrayList<ActionListener<NetworkEvent>>();
    private ConnectionRequest.CachingMode cache;
    private boolean fetched;
    private Boolean postParameters;
    private Byte priority;
    private boolean insecure;
    private Boolean useBoolean;
    private Boolean useLongs;
    private RequestAuthorizer authorizer;

    RequestBuilder(String method, String url) {
        this.method = method;
        this.url = url;
    }

    private static PropertyBusinessObject createBusinessObject(Class type, Map response) throws InstantiationException, IllegalAccessException {
        PropertyBusinessObject pb = (PropertyBusinessObject) type.newInstance();
        pb.getPropertyIndex().populateFromMap(response);
        return pb;
    }

    private static List<PropertyBusinessObject> buildBusinessObjectList(Class type, List<Map> lst) throws InstantiationException, IllegalAccessException {
        List<PropertyBusinessObject> result = new ArrayList<PropertyBusinessObject>();
        for (Map m : lst) {
            result.add(createBusinessObject(type, m));
        }
        return result;
    }

    private void checkFetched() {
        if (fetched) {
            throw new RuntimeException("This method can't be invoked after a request was sent");
        }
    }

    /// Turns off checking to make sure that SSL certificate is valid.
    ///
    /// #### Parameters
    ///
    /// - `insecure`: true to disable ssl certificate checking
    ///
    /// #### Returns
    ///
    /// this request builder
    public RequestBuilder insecure(boolean insecure) {
        this.insecure = insecure;
        return this;
    }

    /// Indicates if JSON should treat boolean values as Boolean. This values is set implicitly to true when reading property business objects
    ///
    /// #### Parameters
    ///
    /// - `useBoolean`: true to return Boolean objects in JSON Maps
    ///
    /// #### Returns
    ///
    /// this request builder
    public RequestBuilder useBoolean(boolean useBoolean) {
        this.useBoolean = useBoolean;
        return this;
    }

    /// Indicates if JSON should treat non-decimal numeric values as Long. If not set, uses the current default
    /// from the static value in JSONParser.isUseLongs
    ///
    /// #### Parameters
    ///
    /// - `useLongs`: true to return Long objects in JSON Maps
    ///
    /// #### Returns
    ///
    /// this request builder
    public RequestBuilder useLongs(boolean useLongs) {
        this.useLongs = useLongs;
        return this;
    }

    /// Sets the caching mode for this request, see `com.codename1.io.ConnectionRequest#getCacheMode()`
    ///
    /// #### Parameters
    ///
    /// - `cache`: the cache mode
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder cacheMode(ConnectionRequest.CachingMode cache) {
        this.cache = cache;
        return this;
    }

    /// Overrides the default behavior of methods so they can be sent using the post/get method
    ///
    /// #### Parameters
    ///
    /// - `postParameters`: true to force post, false to use get method. Defaults to true for all methods other than GET
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder postParameters(Boolean postParameters) {
        this.postParameters = postParameters;
        return this;
    }

    /// Sets the value of the content type
    ///
    /// #### Parameters
    ///
    /// - `s`: the content type
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder contentType(String s) {
        checkFetched();
        contentType = s;
        return this;
    }

    /// Sets the priority of the request.
    ///
    /// #### Parameters
    ///
    /// - `priority`: The priority.
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance.
    ///
    /// #### See also
    ///
    /// - ConnectionRequest#setPriority(byte)
    public RequestBuilder priority(byte priority) {
        checkFetched();
        this.priority = priority;
        return this;
    }

    /// Sets the cookiesEnabled parameter.
    ///
    /// #### Parameters
    ///
    /// - `cookiesEnabled`: True to enable cookies. False to disable.
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance.
    ///
    public RequestBuilder cookiesEnabled(boolean cookiesEnabled) {
        checkFetched();
        this.cookiesEnabled = cookiesEnabled;
        return this;
    }

    /// Add a path param to the request.
    /// For example if the request url is: http://domain.com/users/{id}
    /// The path param can be - key="id", value="1"
    /// When the request executes the path would be: http://domain.com/users/1
    ///
    /// #### Parameters
    ///
    /// - `key`: the identifier key in the request.
    ///
    /// - `value`: the value to replace in the url
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder pathParam(String key, String value) {
        checkFetched();
        pathParams.put(key, value);
        return this;
    }

    /// Add a query parameter to the request
    ///
    /// #### Parameters
    ///
    /// - `key`: param key
    ///
    /// - `value`: param value
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder queryParam(String key, String value) {
        checkFetched();
        queryParams.put(key, value);
        return this;
    }

    /// Add multiple query parameter values to the request using same key.
    ///
    /// #### Parameters
    ///
    /// - `key`: param key
    ///
    /// - `values`: param values
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    ///
    public RequestBuilder queryParam(String key, String[] values) {
        checkFetched();
        queryParams.put(key, values);
        return this;
    }

    /// Add a header to the request
    ///
    /// #### Parameters
    ///
    /// - `key`
    ///
    /// - `value`
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder header(String key, String value) {
        checkFetched();
        headers.put(Objects.requireNonNull(key, "Header key cannot be null"),
                Objects.requireNonNull(value, "Header value cannot be null"));
        return this;
    }

    /// Sets the request body
    ///
    /// #### Parameters
    ///
    /// - `bodyContent`: request body content
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder body(final String bodyContent) {
        checkFetched();
        this.body = new BodyData(bodyContent);
        return this;
    }

    /// Sets the request body lazily.
    ///
    /// #### Parameters
    ///
    /// - `body`: Wrapper for the request body that knows how to append to an output stream.
    ///
    /// #### Returns
    ///
    /// RequestBuilder instances
    ///
    /// #### See also
    ///
    /// - #body(java.lang.String)
    public RequestBuilder body(Data body) {
        checkFetched();
        this.body = body;
        return this;
    }

    /// Sets the request body to the JSON matching the given object
    ///
    /// #### Parameters
    ///
    /// - `body`: request body
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder body(PropertyBusinessObject body) {
        body(body.getPropertyIndex().toJSON());
        return this;
    }

    /// In case of an error this method is invoked asynchronously to process
    /// the error content with the byte array data
    ///
    /// #### Parameters
    ///
    /// - `err`: the content of the error response
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder onErrorCodeBytes(ErrorCodeHandler<byte[]> err) {
        checkFetched();
        byteArrayErrorCallback = err;
        return this;
    }

    /// In case of an error this method is invoked asynchronously to process
    /// the error content with the JSON data
    ///
    /// #### Parameters
    ///
    /// - `err`: the content of the error response
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder onErrorCodeJSON(ErrorCodeHandler<Map> err) {
        checkFetched();
        jsonErrorCallback = err;
        return this;
    }

    /// In case of an error this method is invoked asynchronously to process
    /// the error content with the JSON data and places it into a business
    /// object in the callback
    ///
    /// #### Parameters
    ///
    /// - `err`: the content of the error response
    ///
    /// - `errorClass`: the class of the business object into which the data is parsed
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder onErrorCode(ErrorCodeHandler<PropertyBusinessObject> err, Class errorClass) {
        checkFetched();
        propertyErrorCallback = err;
        errorHandlerPropertyType = errorClass;
        return this;
    }

    /// In case of an error this method is invoked asynchronously to process
    /// the error content with the JSON data
    ///
    /// #### Parameters
    ///
    /// - `err`: the content of the error response
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    /// Whether this request may follow a redirect. Requests follow them by default.
    ///
    /// Turn it off for a request that carries CREDENTIALS. A redirect is followed with the same
    /// headers, so a 307 hands the Authorization header -- and the body -- to whatever host the
    /// response names, including an `http://` one, which silently undoes a caller that was
    /// careful to use HTTPS. A 302 or 303 is not safer, only different: it turns a POST into a
    /// GET and the final 2xx then reports success for a write that never happened.
    ///
    /// `ConnectionRequest` has always had this per request; this passes it through, which is all
    /// that was missing.
    ///
    /// #### Parameters
    ///
    /// - `follow`: false to refuse redirects
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder followRedirects(boolean follow) {
        checkFetched();
        followRedirects = Boolean.valueOf(follow);
        return this;
    }

    public RequestBuilder onErrorCodeString(ErrorCodeHandler<String> err) {
        checkFetched();
        stringErrorCallback = err;
        return this;
    }

    /// Invoked for exceptions or failures such as disconnect.  Replaces any existing
    /// callbacks previously registered with `#onError(com.codename1.ui.events.ActionListener)`
    ///
    /// #### Parameters
    ///
    /// - `error`: callback for a networking error
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    ///
    /// #### See also
    ///
    /// - #onError(com.codename1.ui.events.ActionListener, boolean)
    public RequestBuilder onError(ActionListener<NetworkEvent> error) {
        return onError(error, true);
    }

    /// Invoked for exceptions or failures such as disconnect
    ///
    /// #### Parameters
    ///
    /// - `error`: callback for a networking error
    ///
    /// - `replace`: @param replace If true, replaces the existing errorCallback(s) with the handler
    /// provided.
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    ///
    public RequestBuilder onError(ActionListener<NetworkEvent> error, boolean replace) {
        checkFetched();
        if (replace) {
            errorCallbacks.clear();
        }
        errorCallbacks.add(error);
        return this;
    }

    /// Sets the request timeout
    ///
    /// #### Parameters
    ///
    /// - `timeout`: request timeout in milliseconds
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder timeout(int timeout) {
        checkFetched();
        this.timeout = timeout;
        return this;
    }

    /// Sets the request read timeout.  Only used if `ConnectionRequest#isReadTimeoutSupported()`
    /// is true on this platform.
    ///
    /// #### Parameters
    ///
    /// - `timeout`: The timeout.
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance.
    public RequestBuilder readTimeout(int timeout) {
        checkFetched();
        this.readTimeout = timeout;
        return this;
    }

    /// Sets the request to be a gzip request
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder gzip() {
        header("Accept-Encoding", "gzip");
        return this;
    }

    /// Add accept json header to the request
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder acceptJson() {
        header("Accept", "application/json");
        return this;
    }

    /// Sets both the content type and accept headers to "application/json"
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder jsonContent() {
        return contentType("application/json").
                header("Accept", "application/json");
    }

    /// Add a basic authentication Authorization header
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder basicAuth(String username, String password) {
        header("Authorization", "Basic " + Base64.encodeNoNewline(StringUtil.getBytes(username + ":" + password)));
        return this;
    }

    /// Add an authorization bearer header, this is shorthand for
    /// `header("Authorization", "Bearer " + token)`
    ///
    /// #### Parameters
    ///
    /// - `token`: the authorization token
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder bearer(String token) {
        header("Authorization", "Bearer " + token);
        return this;
    }

    /// Gives the request an authorizer: the source of its `Authorization` header, renewed
    /// and sent again once if the service answers `401`. See [RequestAuthorizer].
    ///
    /// Without this call the request uses whatever
    /// [com.codename1.io.NetworkManager#setAuthorizer(String, RequestAuthorizer)] registered
    /// for its URL. A header set with [#header(String, String)], [#bearer(String)] or
    /// [#basicAuth(String, String)] wins over either. The blocking methods of this builder,
    /// such as [#getAsString()], return the final answer like the asynchronous ones: a
    /// renewal and the second attempt happen before they do.
    ///
    /// #### Parameters
    ///
    /// - `authorizer`: the authorizer, or [RequestAuthorizer#NONE] to send this request
    ///   without even the default one
    ///
    /// #### Returns
    ///
    /// RequestBuilder instance
    public RequestBuilder authorizer(RequestAuthorizer authorizer) {
        checkFetched();
        this.authorizer = authorizer;
        return this;
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback
    ///
    /// #### Parameters
    ///
    /// - `callback`: invoked with the result of the builder query
    ///
    /// #### Returns
    ///
    /// the ConnectionRequest instance
    public ConnectionRequest fetchAsString(final OnComplete<Response<String>> callback) {
        return getAsStringAsyncImpl(callback);
    }

    private ConnectionRequest getAsStringAsyncImpl(final Object callback) {
        final Connection request = createRequest(false);
        request.addResponseListener(new GetAsStringAsyncImplActionListener(request, callback));
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// #### Deprecated
    ///
    /// please use `#fetchAsString(com.codename1.util.OnComplete)` instead
    public void getAsStringAsync(final Callback<Response<String>> callback) {
        getAsStringAsyncImpl(callback);
    }

    /// Executes the request synchronously
    ///
    /// #### Returns
    ///
    /// Response Object
    public Response<String> getAsString() {
        ConnectionRequest request = createRequest(false);
        fetched = true;
        CN.addToQueueAndWait(request);
        Response res = null;
        try {
            byte[] respData = request.getResponseData();
            String resp = null;
            if (respData != null) {
                resp = new String(respData, "UTF-8");
            }
            res = new Response(request.getResponseCode(), resp,
                    request.getResponseErrorMessage());
        } catch (UnsupportedEncodingException ex) {
            ex.printStackTrace();
        }
        return res;
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// #### Returns
    ///
    /// the connection request instance
    public ConnectionRequest fetchAsBytes(final OnComplete<Response<byte[]>> callback) {
        return getAsBytesAsyncImpl(callback);
    }

    private ConnectionRequest getAsBytesAsyncImpl(final Object callback) {
        final Connection request = createRequest(false);
        request.addResponseListener(new GetAsBytesAsyncImplActionListener(request, callback));
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// #### Deprecated
    ///
    /// use `#fetchAsBytes(com.codename1.util.OnComplete)` instead
    public void getAsBytesAsync(final Callback<Response<byte[]>> callback) {
        getAsBytesAsyncImpl(callback);
    }

    /// Executes the request synchronously
    ///
    /// #### Returns
    ///
    /// Response Object
    public Response<byte[]> getAsBytes() {
        ConnectionRequest request = createRequest(false);
        fetched = true;
        CN.addToQueueAndWait(request);
        return new Response(request.getResponseCode(), request.getResponseData(), request.getResponseErrorMessage());
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// #### Returns
    ///
    /// returns the Connection Request object so it can be killed if necessary
    public ConnectionRequest fetchAsJsonMap(final OnComplete<Response<Map>> callback) {
        final Connection request = createRequest(true);
        request.addResponseListener(new FetchAsJsonMapActionListener(request, callback));
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    /// Executes the request asynchronously when the server is expected to return
    /// a **top-level JSON array** (`[{...}, {...}]`). Internally this funnels
    /// through the same JSON parser as `#fetchAsJsonMap(OnComplete)`, which
    /// wraps top-level arrays under the synthetic key `"root"`; this builder
    /// unwraps that key for you so the callback receives the array directly:
    ///
    /// ```java
    /// Rest.get("https://api.example.com/items")
    ///     .header("Authorization", "Bearer " + token)
    ///     .acceptJson()
    ///     .fetchAsJsonList(response -> {
    ///         List items = response.getResponseData();
    ///         renderItems(items);
    ///     });
    /// ```
    ///
    /// If the server returns a JSON object instead of an array, the callback
    /// receives an empty list. If you don't know up-front whether the
    /// response is an array or an object, use `#fetchAsJsonMap(OnComplete)`
    /// and branch on `data.get("root") instanceof List`.
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response (with the unwrapped list) to this
    ///   callback. Always invoked on the EDT.
    ///
    /// #### Returns
    ///
    /// returns the Connection Request object so it can be killed if necessary
    public ConnectionRequest fetchAsJsonList(final OnComplete<Response<List>> callback) {
        final Connection request = createRequest(true);
        request.addResponseListener(new FetchAsJsonListActionListener(request, callback));
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    /// Executes the request asynchronously, parses the JSON response, and
    /// hands the typed DTO to `callback`. Uses the build-time POJO binding
    /// framework: `type` must be annotated with `@Mapped` (see
    /// `com.codename1.annotations.Mapped` /
    /// `com.codename1.mapping.Mappers`) so the build registers a typed
    /// mapper for it.
    ///
    /// ```java
    /// // model
    /// @Mapped public final class Asset {
    ///     @JsonProperty public String id;
    ///     @JsonProperty public String originalFileName;
    /// }
    ///
    /// // call site
    /// Rest.get(url + "/assets/" + id)
    ///     .header("Authorization", "Bearer " + token)
    ///     .acceptJson()
    ///     .fetchAsMapped(Asset.class, response -> {
    ///         Asset a = response.getResponseData();   // already typed -- no Map casts
    ///         render(a);
    ///     });
    /// ```
    ///
    /// Compared to `#fetchAsJsonMap(OnComplete)`: no `(Map) cast`, no
    /// `m.get("id")` boilerplate, no key-typo surprises at runtime. The
    /// per-class mapper is generated by the Maven plugin's
    /// `process-annotations` mojo from the `@Mapped` annotation and lives
    /// in `<basePackage>.generated.<Class>Mapper`.
    ///
    /// If the type has no registered mapper at runtime the request fails: the
    /// `#onError(com.codename1.ui.events.ActionListener)` listeners receive the
    /// `IllegalStateException`, or, when none is registered, the callback
    /// completes with response code -1, `null` data and the exception's message.
    ///
    /// #### Parameters
    ///
    /// - `type`: the `@Mapped` class to deserialise into
    /// - `callback`: invoked on the EDT with the typed result
    ///
    /// #### Returns
    ///
    /// the Connection Request object so it can be killed if necessary
    public <T> ConnectionRequest fetchAsMapped(final Class<T> type, final OnComplete<Response<T>> callback) {
        final Connection request = createRequest(true);
        request.addResponseListener(new FetchAsMappedActionListener<T>(request, type, callback, errorCallbacks));
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    /// List-typed variant of `#fetchAsMapped(Class, OnComplete)`. Use when
    /// the server returns a top-level JSON array of DTOs:
    ///
    /// ```java
    /// Rest.get(url + "/albums")
    ///     .header("Authorization", "Bearer " + token)
    ///     .acceptJson()
    ///     .fetchAsMappedList(Album.class, response -> {
    ///         List<Album> albums = response.getResponseData();
    ///         renderAlbums(albums);
    ///     });
    /// ```
    ///
    /// Internally goes through the same `{"root": [...]}` envelope as
    /// `#fetchAsJsonList(OnComplete)`, then maps each element through the
    /// registered mapper for `type`.
    ///
    /// #### Parameters
    ///
    /// - `type`: the per-element `@Mapped` class
    /// - `callback`: invoked on the EDT with `List<T>` data
    ///
    /// #### Returns
    ///
    /// the Connection Request object so it can be killed if necessary
    public <T> ConnectionRequest fetchAsMappedList(final Class<T> type, final OnComplete<Response<List<T>>> callback) {
        final Connection request = createRequest(true);
        request.addResponseListener(new FetchAsMappedListActionListener<T>(request, type, callback, errorCallbacks));
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback. This fetches JSON data and parses it into a properties business object
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// - `type`: the class of the business object returned
    ///
    /// #### Returns
    ///
    /// returns the Connection Request object so it can be killed if necessary
    public ConnectionRequest fetchAsProperties(final OnComplete<Response<PropertyBusinessObject>> callback, final Class type) {
        useBoolean(true);
        final Connection request = createRequest(true);
        request.addResponseListener(new FetchAsPropertiesActionListener(request, type, callback));
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// #### Returns
    ///
    /// returns the Connection Request object so it can be killed if necessary
    ///
    /// #### Deprecated
    ///
    /// use `#fetchAsJsonMap(com.codename1.util.OnComplete)` instead
    public ConnectionRequest getAsJsonMap(final SuccessCallback<Response<Map>> callback) {
        return getAsJsonMap(callback, null);
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// - `onError`: the error callback
    ///
    /// #### Returns
    ///
    /// returns the Connection Request object so it can be killed if necessary
    ///
    /// #### Deprecated
    ///
    /// use `#fetchAsJsonMap(com.codename1.util.OnComplete)` instead
    public ConnectionRequest getAsJsonMap(final SuccessCallback<Response<Map>> callback, final FailureCallback<? extends Object> onError) {
        final Connection request = createRequest(true);
        request.addResponseListener(new GetAsJsonMapActionListener(request, onError, callback));
        bindOnError(request, onError);
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    private void bindOnError(final ConnectionRequest req, final FailureCallback<? extends Object> f) {
        if (f == null) {
            return;
        }
        req.addResponseCodeListener(new BindOnErrorResponseCodeActionListener(f));
        req.addExceptionListener(new BindOnErrorExceptionActionListener(f));
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// #### Deprecated
    ///
    /// use `#fetchAsJsonMap(com.codename1.util.OnComplete)` instead
    public void getAsJsonMapAsync(final Callback<Response<Map>> callback) {
        getAsJsonMap(callback, callback);
    }

    /// Executes the request synchronously
    ///
    /// #### Returns
    ///
    /// Response Object
    public Response<Map> getAsJsonMap() {
        ConnectionRequest request = createRequest(true);
        fetched = true;
        CN.addToQueueAndWait(request);
        Map response = ((Connection) request).json;
        return new Response(request.getResponseCode(), response, request.getResponseErrorMessage());
    }

    /// Executes the request synchronously
    ///
    /// #### Parameters
    ///
    /// - `type`: the type of the business object to create
    ///
    /// #### Returns
    ///
    /// Response Object
    public Response<PropertyBusinessObject> getAsProperties(Class type) {
        useBoolean(true);
        ConnectionRequest request = createRequest(true);
        fetched = true;
        CN.addToQueueAndWait(request);
        if (((Connection) request).isFailurePassedOn()) {
            return new Response(request.getResponseCode(), null, request.getResponseErrorMessage());
        }
        Map response = ((Connection) request).json;
        try {
            PropertyBusinessObject pb = createBusinessObject(type, response);
            return new Response(request.getResponseCode(), pb, request.getResponseErrorMessage());
        } catch (InstantiationException err) {
            Log.e(err);
            throw new RuntimeException(err.toString(), err);
        } catch (IllegalAccessException err) {
            Log.e(err);
            throw new RuntimeException(err.toString(), err);
        } catch (RuntimeException err) {
            Log.e(err);
            throw new RuntimeException(err.toString(), err);
        }
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback. This fetches JSON data and parses it into a properties business object
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// - `type`: the class of the business object returned
    ///
    /// - `root`: the root element's key of the structured content
    ///
    /// #### Returns
    ///
    /// returns the Connection Request object so it can be killed if necessary
    public ConnectionRequest fetchAsPropertyList(final OnComplete<Response<List<PropertyBusinessObject>>> callback, final Class type, final String root) {
        useBoolean(true);
        final Connection request = createRequest(true);
        request.addResponseListener(new FetchAsPropertyListActionListener(request, root, type, callback));
        fetched = true;
        CN.addToQueue(request);
        return request;
    }

    /// Executes the request asynchronously and writes the response to the provided
    /// Callback. This fetches JSON data and parses it into a properties business object
    ///
    /// #### Parameters
    ///
    /// - `callback`: writes the response to this callback
    ///
    /// - `type`: the class of the business object returned
    ///
    /// #### Returns
    ///
    /// returns the Connection Request object so it can be killed if necessary
    public ConnectionRequest fetchAsPropertyList(final OnComplete<Response<List<PropertyBusinessObject>>> callback, final Class type) {
        return fetchAsPropertyList(callback, type, "root");
    }

    /// Executes the request synchronously
    ///
    /// #### Parameters
    ///
    /// - `type`: the type of the business object to create
    ///
    /// - `root`: the root element's key of the structured content
    ///
    /// #### Returns
    ///
    /// Response Object
    public Response<List<PropertyBusinessObject>> getAsPropertyList(Class type, String root) {
        useBoolean(true);
        ConnectionRequest request = createRequest(true);
        fetched = true;
        CN.addToQueueAndWait(request);
        if (((Connection) request).isFailurePassedOn()) {
            return new Response(request.getResponseCode(), java.util.Collections.emptyList(), request.getResponseErrorMessage());
        }
        Map response = ((Connection) request).json;
        try {
            if (response == null) {
                return null;
            }
            List<Map> lst = (List<Map>) response.get(root);
            if (lst == null) {
                return null;
            }
            List<PropertyBusinessObject> result = buildBusinessObjectList(type, lst);
            return new Response(request.getResponseCode(), result, request.getResponseErrorMessage());
        } catch (InstantiationException err) {
            Log.e(err);
            throw new RuntimeException(err.toString(), err);
        } catch (IllegalAccessException err) {
            Log.e(err);
            throw new RuntimeException(err.toString(), err);
        } catch (RuntimeException err) {
            Log.e(err);
            throw new RuntimeException(err.toString(), err);
        }
    }

    /// Executes the request synchronously
    ///
    /// #### Parameters
    ///
    /// - `type`: the type of the business object to create
    ///
    /// #### Returns
    ///
    /// Response Object
    public Response<List<PropertyBusinessObject>> getAsPropertyList(Class type) {
        return getAsPropertyList(type, "root");
    }

    public String getRequestUrl() {
        return this.url;
    }

    private JSONParser createJSONParser() {
        JSONParser jp = new JSONParser();
        if (useBoolean != null) {
            jp.setUseBooleanInstance(useBoolean);
        }
        if (useLongs != null) {
            jp.setUseLongsInstance(useLongs);
        }
        return jp;
    }

    private Connection createRequest(boolean parseJson) {
        Connection req = new Connection(parseJson);
        for (Map.Entry<String, String> entry : pathParams.entrySet()) {
            String key = entry.getKey();
            url = StringUtil.replaceAll(url, "{" + key + "}", entry.getValue());
        }
        if (contentType != null) {
            req.setContentType(contentType);
        }
        req.setFailSilently(hasErrorCodeHandler());
        if (followRedirects != null) {
            // Only when the CALLER said so. Applying the field unconditionally would push this
            // builder's default over ConnectionRequest.setDefaultFollowRedirects for every
            // request that never asked, and testing it as a plain boolean made an explicit
            // followRedirects(true) unreachable whenever the global default was false -- which is
            // the opposite of a per-request setting.
            req.setFollowRedirects(followRedirects.booleanValue());
        }
        if (cache != null) {
            req.setCacheMode(cache);
        }
        req.setReadResponseForErrors(true);
        req.setDuplicateSupported(true);
        req.setUrl(url);
        req.setHttpMethod(method);
        if (postParameters == null) {
            req.setPost("POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method));
        } else {
            req.setPost(postParameters);
        }
        if (body != null) {
            req.setRequestBody(body);
            req.setWriteRequest(true);
        }
        if (timeout != null) {
            req.setTimeout(timeout);
        }
        if (readTimeout != null) {
            req.setReadTimeout(readTimeout);
        }
        for (Map.Entry<String, Object> entry : queryParams.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof String[]) {
                req.addArgument(key, (String[]) value);
            } else {
                req.addArgument(key, (String) value);
            }
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            req.addRequestHeader(entry.getKey(), entry.getValue());
        }
        for (ActionListener<NetworkEvent> l : errorCallbacks) {
            req.addExceptionListener(l);
        }

        req.setInsecure(insecure);
        if (authorizer != null) {
            req.setAuthorizer(authorizer);
        }
        if (cookiesEnabled != null) {
            req.setCookiesEnabled(cookiesEnabled);
        }
        if (priority != null) {
            req.setPriority(priority);
        }

        return req;
    }

    private boolean hasErrorCodeHandler() {
        return byteArrayErrorCallback != null
                || stringErrorCallback != null
                || jsonErrorCallback != null
                || propertyErrorCallback != null;
    }

    private static class FetchAsPropertyListActionListener implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final String root;
        private final Class type;
        private final OnComplete<Response<List<PropertyBusinessObject>>> callback;

        public FetchAsPropertyListActionListener(Connection request, String root, Class type, OnComplete<Response<List<PropertyBusinessObject>>> callback) {
            this.request = request;
            this.root = root;
            this.type = type;
            this.callback = callback;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            Response res = null;
            if (request.isFailurePassedOn()) {
                callback.completed(new Response(evt.getResponseCode(), java.util.Collections.emptyList(), evt.getMessage()));
                return;
            }
            Map response = (Map) evt.getMetaData();
            if (response == null) {
                return;
            }
            List<Map> lst = (List<Map>) response.get(root);
            if (lst == null) {
                return;
            }
            try {
                List<PropertyBusinessObject> result = buildBusinessObjectList(type, lst);
                res = new Response(evt.getResponseCode(), result, evt.getMessage());
                callback.completed(res);
            } catch (InstantiationException err) {
                Log.e(err);
                throw new RuntimeException(err.toString(), err);
            } catch (IllegalAccessException err) {
                Log.e(err);
                throw new RuntimeException(err.toString(), err);
            } catch (RuntimeException err) {
                Log.e(err);
                throw new RuntimeException(err.toString(), err);
            }
        }
    }

    private static class BindOnErrorExceptionActionListener implements ActionListener<NetworkEvent> {
        private final FailureCallback<?> f;

        public BindOnErrorExceptionActionListener(FailureCallback<? extends Object> f) {
            this.f = f;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            evt.consume();
            f.onError(null, evt.getError(), evt.getResponseCode(), evt.getMessage());
        }
    }

    private static class BindOnErrorResponseCodeActionListener implements ActionListener<NetworkEvent> {
        private final FailureCallback<?> f;

        public BindOnErrorResponseCodeActionListener(FailureCallback<? extends Object> f) {
            this.f = f;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            evt.consume();
            f.onError(null, evt.getError(), evt.getResponseCode(), evt.getMessage());
        }
    }

    private static class GetAsJsonMapActionListener implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final FailureCallback<?> onError;
        private final SuccessCallback<Response<Map>> callback;

        public GetAsJsonMapActionListener(Connection request, FailureCallback<? extends Object> onError, SuccessCallback<Response<Map>> callback) {
            this.request = request;
            this.onError = onError;
            this.callback = callback;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            if (onError != null) {
                // this is an error response code and should be handled as an error
                if (evt.getResponseCode() > 310) {
                    return;
                }
            }
            Response res = null;
            Map response = (Map) evt.getMetaData();
            res = new Response(evt.getResponseCode(), response, evt.getMessage());
            callback.onSucess(res);
        }
    }

    private static class FetchAsPropertiesActionListener implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final Class type;
        private final OnComplete<Response<PropertyBusinessObject>> callback;

        public FetchAsPropertiesActionListener(Connection request, Class type, OnComplete<Response<PropertyBusinessObject>> callback) {
            this.request = request;
            this.type = type;
            this.callback = callback;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            Response res = null;
            if (request.isFailurePassedOn()) {
                callback.completed(new Response(evt.getResponseCode(), null, evt.getMessage()));
                return;
            }
            Map response = (Map) evt.getMetaData();
            try {
                PropertyBusinessObject pb = createBusinessObject(type, response);
                res = new Response(evt.getResponseCode(), pb, evt.getMessage());
                callback.completed(res);
            } catch (InstantiationException err) {
                Log.e(err);
                throw new RuntimeException(err.toString(), err);
            } catch (IllegalAccessException err) {
                Log.e(err);
                throw new RuntimeException(err.toString(), err);
            } catch (RuntimeException err) {
                Log.e(err);
                throw new RuntimeException(err.toString(), err);
            }
        }
    }

    private static class FetchAsJsonMapActionListener implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final OnComplete<Response<Map>> callback;

        public FetchAsJsonMapActionListener(Connection request, OnComplete<Response<Map>> callback) {
            this.request = request;
            this.callback = callback;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            Response res = null;
            Map response = (Map) evt.getMetaData();
            res = new Response(evt.getResponseCode(), response, evt.getMessage());
            callback.completed(res);
        }
    }

    private static class FetchAsJsonListActionListener implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final OnComplete<Response<List>> callback;

        public FetchAsJsonListActionListener(Connection request, OnComplete<Response<List>> callback) {
            this.request = request;
            this.callback = callback;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            // The JSONParser wraps top-level arrays under "root".
            Map parsed = (Map) evt.getMetaData();
            List list;
            if (parsed != null && parsed.get("root") instanceof List) {
                list = (List) parsed.get("root");
            } else {
                list = java.util.Collections.emptyList();
            }
            Response res = new Response(evt.getResponseCode(), list, evt.getMessage());
            callback.completed(res);
        }
    }

    /// Routes a JSON-object response through the build-time POJO mapping
    /// framework. A type with no registered mapper (typical cause: forgot
    /// `@Mapped` on the class, or the process-annotations Mojo didn't run)
    /// fails the request, whatever the body.
    private static class FetchAsMappedActionListener<T> implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final Class<T> type;
        private final OnComplete<Response<T>> callback;
        private final List<ActionListener<NetworkEvent>> errorListeners;

        public FetchAsMappedActionListener(Connection request, Class<T> type, OnComplete<Response<T>> callback,
                List<ActionListener<NetworkEvent>> errorListeners) {
            this.request = request;
            this.type = type;
            this.callback = callback;
            this.errorListeners = new ArrayList<ActionListener<NetworkEvent>>(errorListeners);
        }

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            // Looked up before the body is: a missing mapper fails the request
            // even when the answer is null or empty, which would otherwise hide it.
            com.codename1.mapping.Mapper<T> m = requireMapper(request, type, errorListeners, callback);
            if (m == null) {
                return;
            }
            if (request.isFailurePassedOn()) {
                callback.completed(new Response<T>(evt.getResponseCode(), null, evt.getMessage()));
                return;
            }
            Map<String, Object> parsed = (Map<String, Object>) evt.getMetaData();
            T result = parsed == null ? null : m.fromMap(parsed);
            Response<T> res = new Response<T>(evt.getResponseCode(), result, evt.getMessage());
            callback.completed(res);
        }
    }

    /// Looks up the mapper for `type`. A missing one is a programming error,
    /// but thrown from a response listener it would only reach the network
    /// thread's log while the caller waited forever, so it is delivered as a
    /// failure instead: to the error listeners when there are any, otherwise
    /// as a completed response with code -1 and `null` data. Answers `null`
    /// once the failure has been delivered.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T> com.codename1.mapping.Mapper<T> requireMapper(Connection request, Class<T> type,
            List<ActionListener<NetworkEvent>> errorListeners, OnComplete callback) {
        try {
            return com.codename1.mapping.Mappers.require(type);
        } catch (IllegalStateException err) {
            if (errorListeners.isEmpty()) {
                callback.completed(new Response(-1, null, err.getMessage()));
            } else {
                NetworkEvent evt = new NetworkEvent(request, err);
                for (ActionListener<NetworkEvent> l : errorListeners) {
                    l.actionPerformed(evt);
                }
            }
            return null;
        }
    }

    /// List-typed mapped variant. Pulls the array out of the top-level
    /// JSON envelope (same as `FetchAsJsonListActionListener`), then maps
    /// each element through the registered mapper for `type`.
    private static class FetchAsMappedListActionListener<T> implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final Class<T> type;
        private final OnComplete<Response<List<T>>> callback;
        private final List<ActionListener<NetworkEvent>> errorListeners;

        public FetchAsMappedListActionListener(Connection request, Class<T> type, OnComplete<Response<List<T>>> callback,
                List<ActionListener<NetworkEvent>> errorListeners) {
            this.request = request;
            this.type = type;
            this.callback = callback;
            this.errorListeners = new ArrayList<ActionListener<NetworkEvent>>(errorListeners);
        }

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            // As in FetchAsMappedActionListener: the mapper first, whatever the body.
            com.codename1.mapping.Mapper<T> m = requireMapper(request, type, errorListeners, callback);
            if (m == null) {
                return;
            }
            if (request.isFailurePassedOn()) {
                callback.completed(new Response<List<T>>(evt.getResponseCode(), java.util.Collections.<T>emptyList(), evt.getMessage()));
                return;
            }
            Map parsed = (Map) evt.getMetaData();
            List raw = null;
            if (parsed != null && parsed.get("root") instanceof List) {
                raw = (List) parsed.get("root");
            }
            List<T> out;
            if (raw == null) {
                out = java.util.Collections.emptyList();
            } else {
                out = new ArrayList<T>(raw.size());
                for (Object e : raw) {
                    if (e instanceof Map) {
                        Map<String, Object> mm = (Map<String, Object>) e;
                        out.add(m.fromMap(mm));
                    }
                }
            }
            Response<List<T>> res = new Response<List<T>>(evt.getResponseCode(), out, evt.getMessage());
            callback.completed(res);
        }
    }

    private static class GetAsBytesAsyncImplActionListener implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final Object callback;

        public GetAsBytesAsyncImplActionListener(Connection request, Object callback) {
            this.request = request;
            this.callback = callback;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            Response res = null;
            res = new Response(evt.getResponseCode(), evt.getConnectionRequest().getResponseData(), evt.getMessage());
            if (callback instanceof Callback) {
                ((Callback) callback).onSucess(res);
            } else {
                ((OnComplete) callback).completed(res);
            }
        }
    }

    private static class GetAsStringAsyncImplActionListener implements ActionListener<NetworkEvent> {
        private final Connection request;
        private final Object callback;

        public GetAsStringAsyncImplActionListener(Connection request, Object callback) {
            this.request = request;
            this.callback = callback;
        }

        @Override
        public void actionPerformed(NetworkEvent evt) {
            if (request.errorCode) {
                return;
            }
            Response res = null;
            try {
                res = new Response(evt.getResponseCode(), new String(evt.getConnectionRequest().getResponseData(), "UTF-8"), evt.getMessage());
                if (callback instanceof Callback) {
                    ((Callback) callback).onSucess(res);
                } else {
                    ((OnComplete<Response<String>>) callback).completed(res);
                }
            } catch (UnsupportedEncodingException ex) {
                ex.printStackTrace();
            }
        }
    }

    private static class BodyData implements Data {
        private final String bodyContent;

        public BodyData(String bodyContent) {
            this.bodyContent = bodyContent;
        }

        @Override
        public void appendTo(OutputStream output) throws IOException {
            output.write(bodyContent.getBytes("UTF-8"));
        }

        @Override
        public long getSize() throws IOException {
            return bodyContent.getBytes("UTF-8").length;
        }
    }

    class Connection extends GZConnectionRequest {
        boolean errorCode;
        Map json;
        private boolean parseJSON;
        private ErrorCodeHandler errorHandler;
        private Object errorObject;

        public Connection(boolean parseJSON) {
            this.parseJSON = parseJSON;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Connection)) {
                return false;
            }
            Connection that = (Connection) o;
            return super.equals(o) &&
                    errorCode == that.errorCode &&
                    parseJSON == that.parseJSON &&
                    (json == null ? that.json == null : json.equals(that.json)) &&
                    (errorHandler == null ? that.errorHandler == null : errorHandler.equals(that.errorHandler)) &&
                    (errorObject == null ? that.errorObject == null : errorObject.equals(that.errorObject));
        }

        /// {@inheritDoc}
        @Override
        public int hashCode() {
            int result = super.hashCode();
            result = 31 * result + (parseJSON ? 1 : 0);
            return result;
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            if (byteArrayErrorCallback != null || stringErrorCallback != null ||
                    jsonErrorCallback != null || propertyErrorCallback != null) {
                errorCode = true;
            } else {
                super.handleErrorResponseCode(code, message);
            }
        }

        /// With the `modernDefaults` build hint every callback gets an error status, and with it the
        /// body as far as its type can hold it.
        @Override
        protected boolean isErrorCodeInResponse() {
            return "true".equals(CN.getProperty("modernDefaults", "false"));
        }

        /// Whether this is the answer to a request that failed, which the callback is told.
        boolean isFailurePassedOn() {
            return !errorCode && getResponseCode() >= 400 && isErrorCodeInResponse();
        }

        /// The body of an error can be anything, such as the page of a proxy: null when it isn't JSON.
        private Map parseErrorBody(InputStream input) throws IOException {
            String body = Util.readToString(input, "UTF-8");
            try {
                JSONParser.parseStrict(body);
            } catch (IOException notJson) {
                return null;
            }
            return createJSONParser().parseJSON(new StringReader(body));
        }

        @Override
        protected void readUnzipedResponse(InputStream input) throws IOException {
            if (errorCode) {
                if (byteArrayErrorCallback != null) {
                    super.readUnzipedResponse(input);
                    errorObject = getResponseData();
                    errorHandler = byteArrayErrorCallback;
                    return;
                }
                if (stringErrorCallback != null) {
                    super.readUnzipedResponse(input);
                    errorObject = new String(getResponseData(), "UTF-8");
                    errorHandler = stringErrorCallback;
                    return;
                }
                if (jsonErrorCallback != null) {
                    JSONParser jp = createJSONParser();
                    errorObject = jp.parseJSON(new InputStreamReader(input, "UTF-8"));
                    errorHandler = jsonErrorCallback;
                    return;
                }
                if (propertyErrorCallback != null) {
                    try {
                        JSONParser jp = createJSONParser();
                        Map m = jp.parseJSON(new InputStreamReader(input, "UTF-8"));
                        PropertyBusinessObject pb = (PropertyBusinessObject) errorHandlerPropertyType.newInstance();
                        pb.getPropertyIndex().populateFromMap(m);
                        errorObject = pb;
                        errorHandler = propertyErrorCallback;
                    } catch (InstantiationException err) {
                        Log.e(err);
                        throw new IOException(err.toString(), err);
                    } catch (IllegalAccessException err) {
                        Log.e(err);
                        throw new IOException(err.toString(), err);
                    }
                }
                return;
            }
            if (parseJSON) {
                if (isFailurePassedOn()) {
                    json = parseErrorBody(input);
                } else {
                    JSONParser parser = createJSONParser();
                    json = parser.parseJSON(new InputStreamReader(input, "UTF-8"));
                }
                if (hasResponseListeners() && !isKilled()) {
                    fireResponseListener(new NetworkEvent(this, json));
                }
                return;
            }
            super.readUnzipedResponse(input);
        }

        @Override
        protected void postResponse() {
            if (errorHandler != null) {
                errorHandler.onError(new Response(getResponseCode(), errorObject, getResponseErrorMessage()));
            }
        }

    }
}
