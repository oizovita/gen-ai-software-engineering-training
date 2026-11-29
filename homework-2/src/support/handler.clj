(ns support.handler
  "HTTP layer: routes, request parsing and error mapping. Use cases live in
  support.service; validation rules in support.model."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [jsonista.core :as json]
            [muuntaja.core :as muuntaja]
            [reitit.ring :as ring]
            [reitit.ring.middleware.exception :as exception]
            [reitit.ring.middleware.muuntaja :as rrmm]
            [reitit.ring.middleware.parameters :as parameters]
            [ring.middleware.multipart-params :refer [wrap-multipart-params]]
            [support.importers :as importers]
            [support.model :as model]
            [support.service :as service]
            [support.store :as store]))

(defn- error-response
  ([status code message] (error-response status code message nil))
  ([status code message details]
   {:status status
    :body (cond-> {:error code :message message}
            details (assoc :details details))}))

(defn- not-found [id]
  (error-response 404 "not_found" (str "Ticket " id " not found")))

(defn- validation-failed [errors]
  (error-response 400 "validation_failed" "Ticket data is invalid" errors))

(defn- invalid-body []
  (error-response 400 "invalid_body" "Request body must be a JSON object"))

(defn- flag?
  "True for ?name=true / 1 / yes in query params or multipart fields."
  [params name]
  (contains? #{"true" "1" "yes"} (some-> (get params name) str str/lower-case)))

;; ---------------------------------------------------------------------------
;; Handlers

(defn create-ticket [{:keys [store]} {:keys [body-params query-params]}]
  (cond
    (not (map? body-params)) (invalid-body)
    :else
    (if-let [errors (model/validate model/TicketInput body-params)]
      (validation-failed errors)
      {:status 201
       :body (service/create-ticket! store body-params (flag? query-params "auto_classify"))})))

(defn list-tickets [{:keys [store]} {:keys [query-params]}]
  (let [filters (into {} (for [[k v] query-params
                               :when (and (string? v) (not (str/blank? v)))]
                           [(keyword k) v]))
        tickets (store/list-tickets store filters)]
    {:status 200 :body {:count (count tickets) :tickets tickets}}))

(defn get-ticket [{:keys [store]} {{:keys [id]} :path-params}]
  (if-let [ticket (store/get-ticket store id)]
    {:status 200 :body ticket}
    (not-found id)))

(defn update-ticket [{:keys [store]} {{:keys [id]} :path-params :keys [body-params]}]
  (cond
    (not (store/get-ticket store id)) (not-found id)
    (not (map? body-params)) (invalid-body)
    :else
    (if-let [errors (model/validate model/TicketUpdate body-params)]
      (validation-failed errors)
      (if-let [ticket (service/update-ticket! store id body-params)]
        {:status 200 :body ticket}
        (not-found id)))))

(defn delete-ticket [{:keys [store]} {{:keys [id]} :path-params}]
  (if (store/delete-ticket! store id)
    {:status 204}
    (not-found id)))

(defn import-tickets [{:keys [store]} {:keys [multipart-params query-params]}]
  (let [file (get multipart-params "file")]
    (if-not (and (map? file) (:tempfile file))
      (error-response 400 "missing_file" "Upload the file as multipart/form-data field \"file\"")
      (let [fmt (importers/detect-format {:format (get multipart-params "format")
                                          :filename (:filename file)
                                          :content-type (:content-type file)})
            auto? (or (flag? query-params "auto_classify") (flag? multipart-params "auto_classify"))]
        (if-not fmt
          (error-response 400 "unsupported_format"
                          "Unsupported file format; use .csv, .json or .xml (or pass format=csv|json|xml)")
          (try
            {:status 201
             :body (service/import-tickets! store fmt (slurp (:tempfile file)) auto?)}
            (catch clojure.lang.ExceptionInfo e
              (if (= :parse-error (:type (ex-data e)))
                (error-response 400 "malformed_file" (ex-message e))
                (throw e)))))))))

(defn auto-classify [{:keys [store]} {{:keys [id]} :path-params :keys [query-params]}]
  (let [{:keys [status ticket classification]}
        (service/auto-classify! store id (flag? query-params "force"))]
    (case status
      :not-found (not-found id)
      :manual-override (error-response 409 "manual_override"
                                       "Ticket has a manual classification; pass ?force=true to overwrite it"
                                       {:classification (:classification ticket)})
      :ok {:status 200
           :body (assoc (select-keys classification [:category :priority :confidence :reasoning :keywords :classified_at])
                        :ticket ticket)})))

(defn classification-log [{:keys [store]} {{:keys [id]} :path-params}]
  (if (store/get-ticket store id)
    {:status 200 :body {:ticket_id id :entries (store/get-log store id)}}
    (not-found id)))

;; ---------------------------------------------------------------------------
;; Wiring

(def ^:private exception-middleware
  (exception/create-exception-middleware
   (merge exception/default-handlers
          {:muuntaja/decode (fn [_ _] (error-response 400 "malformed_json" "Request body is not valid JSON"))
           ::exception/default (fn [e _]
                                 (log/error e "unhandled error")
                                 (error-response 500 "internal_error" "Unexpected server error"))})))

(defn- raw-json
  "Default handlers run outside the router's muuntaja middleware, so their
  bodies are encoded here."
  [response]
  (-> response
      (update :body json/write-value-as-string)
      (assoc-in [:headers "Content-Type"] "application/json; charset=utf-8")))

(defn routes [ctx]
  (let [h (fn [f] (partial f ctx))]
    [["/tickets" {:get (h list-tickets) :post (h create-ticket)}]
     ["/tickets/import" {:post {:handler (h import-tickets)
                                :middleware [wrap-multipart-params]}}]
     ["/tickets/:id" {:get (h get-ticket) :put (h update-ticket) :delete (h delete-ticket)}]
     ["/tickets/:id/auto-classify" {:post (h auto-classify)}]
     ["/tickets/:id/classification-log" {:get (h classification-log)}]]))

(defn app
  "Builds the Ring handler. `ctx` holds shared state, e.g. {:store (store/create-store)}."
  [ctx]
  (ring/ring-handler
   (ring/router (routes ctx)
                {:conflicts nil
                 :data {:muuntaja muuntaja/instance
                        ;; exception sits between response encoding and request
                        ;; decoding so malformed JSON bodies become a JSON 400
                        :middleware [parameters/parameters-middleware
                                     rrmm/format-negotiate-middleware
                                     rrmm/format-response-middleware
                                     exception-middleware
                                     rrmm/format-request-middleware]}})
   (ring/routes
    (ring/create-resource-handler {:path "/" :root "public"})
    (ring/create-default-handler
     {:not-found (constantly (raw-json (error-response 404 "not_found" "Route not found")))
      :method-not-allowed (constantly (raw-json (error-response 405 "method_not_allowed" "Method not allowed")))}))))
