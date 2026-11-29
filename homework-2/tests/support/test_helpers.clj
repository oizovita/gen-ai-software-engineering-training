(ns support.test-helpers
  "Shared builders for tests: valid ticket payloads, fixture access and
  in-process HTTP requests against the Ring handler."
  (:require [clojure.java.io :as io]
            [jsonista.core :as j]
            [ring.mock.request :as mock]
            [support.handler :as handler]
            [support.store :as store]))

(def mapper (j/object-mapper {:decode-key-fn true}))

(defn valid-ticket
  "Minimal valid create payload; override any field with `overrides`."
  ([] (valid-ticket {}))
  ([overrides]
   (merge {:customer_id "CUST-1"
           :customer_email "jane@example.com"
           :customer_name "Jane Doe"
           :subject "Cannot log in"
           :description "I cannot sign in to my account since this morning."}
          overrides)))

(defn fixture-file [name] (io/file "tests/fixtures" name))

(defn fixture [name] (slurp (fixture-file name)))

(defn new-app
  "Returns [app store] with a fresh empty store."
  []
  (let [s (store/create-store)]
    [(handler/app {:store s}) s]))

(defn decode [response]
  (let [body (:body response)]
    (cond
      (nil? body) nil
      (string? body) (when (seq body) (j/read-value body mapper))
      :else (let [s (slurp body)] (when (seq s) (j/read-value s mapper))))))

(defn call
  "Sends a request through the handler; returns {:status :body (decoded)}."
  ([app method path] (call app method path nil))
  ([app method path body]
   (let [req (cond-> (mock/request method path)
               (some? body) (mock/json-body body))
         resp (app req)]
     {:status (:status resp) :body (decode resp) :headers (:headers resp)})))

(defn call-raw
  "Like `call` but with a raw string body and content type."
  [app method path content-type raw]
  (let [resp (app (-> (mock/request method path)
                      (mock/content-type content-type)
                      (mock/body raw)))]
    {:status (:status resp) :body (decode resp)}))

(defn upload
  "Multipart upload of `content` as field \"file\" named `filename`.
  `fields` are extra form fields, e.g. {\"auto_classify\" \"true\"}."
  ([app path filename content] (upload app path filename content {}))
  ([app path filename content fields]
   (let [boundary "----hw2-test-boundary"
         part (fn [headers value] (str "--" boundary "\r\n" headers "\r\n\r\n" value "\r\n"))
         body (str (apply str (for [[k v] fields]
                                (part (str "Content-Disposition: form-data; name=\"" k "\"") v)))
                   (part (str "Content-Disposition: form-data; name=\"file\"; filename=\"" filename "\"\r\n"
                              "Content-Type: application/octet-stream")
                         content)
                   "--" boundary "--\r\n")
         resp (app (-> (mock/request :post path)
                       (mock/content-type (str "multipart/form-data; boundary=" boundary))
                       (mock/body (.getBytes body "UTF-8"))))]
     {:status (:status resp) :body (decode resp)})))
