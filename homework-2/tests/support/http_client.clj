(ns support.http-client
  "Minimal JSON/multipart client over java.net.http for tests that run
  against a real Jetty server."
  (:require [jsonista.core :as j]
            [support.main :as main])
  (:import (java.net URI)
           (java.net.http HttpClient HttpRequest HttpRequest$BodyPublishers HttpResponse$BodyHandlers)))

(def ^:private mapper (j/object-mapper {:decode-key-fn true}))
(def ^:private client (delay (HttpClient/newHttpClient)))

(defn with-server
  "Starts Jetty on a free port, calls (f base-url), always stops the server."
  [f]
  (let [server (main/start {:port 0})]
    (try
      (f (str "http://localhost:" (main/port-of server)))
      (finally (.stop server)))))

(defn- send! [^HttpRequest req]
  (let [resp (.send ^HttpClient @client req (HttpResponse$BodyHandlers/ofString))
        body (.body resp)]
    {:status (.statusCode resp)
     :body (when (seq body)
             (try (j/read-value body mapper) (catch Exception _ body)))}))

(defn request
  ([method url] (request method url nil))
  ([method url body]
   (send! (-> (HttpRequest/newBuilder (URI/create url))
              (.header "Content-Type" "application/json")
              (.method (.toUpperCase (name method))
                       (if (some? body)
                         (HttpRequest$BodyPublishers/ofString (j/write-value-as-string body))
                         (HttpRequest$BodyPublishers/noBody)))
              (.build)))))

(defn upload [url filename ^String content fields]
  (let [boundary "----hw2-it-boundary"
        part (fn [headers value] (str "--" boundary "\r\n" headers "\r\n\r\n" value "\r\n"))
        body (str (apply str (for [[k v] fields]
                               (part (str "Content-Disposition: form-data; name=\"" k "\"") v)))
                  (part (str "Content-Disposition: form-data; name=\"file\"; filename=\"" filename "\"") content)
                  "--" boundary "--\r\n")]
    (send! (-> (HttpRequest/newBuilder (URI/create url))
               (.header "Content-Type" (str "multipart/form-data; boundary=" boundary))
               (.POST (HttpRequest$BodyPublishers/ofString body))
               (.build)))))
