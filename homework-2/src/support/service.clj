(ns support.service
  "Ticket use cases on top of the store: create, update, import and
  classification, including the classification decision log."
  (:require [clojure.tools.logging :as log]
            [support.classifier :as classifier]
            [support.importers :as importers]
            [support.model :as model]
            [support.store :as store]))

(defn- log-decision! [store ticket-id decision]
  (let [entry (assoc decision :ticket_id ticket-id :at (model/now))]
    (log/infof "classification ticket=%s type=%s category=%s priority=%s confidence=%s"
               ticket-id (:type entry) (:category entry) (:priority entry) (:confidence entry))
    (store/append-log! store ticket-id entry)))

(defn- with-classification
  "Applies an automatic classification to a ticket (pure)."
  [ticket result]
  (assoc ticket
         :category (:category result)
         :priority (:priority result)
         :classification (assoc result
                                :classified_at (model/now)
                                :manual_override false)))

(defn- classify-and-log! [store ticket]
  (let [result (classifier/classify ticket)
        ticket (with-classification ticket result)]
    (log-decision! store (:id ticket) (assoc result :type "auto"))
    ticket))

(defn create-ticket!
  "Validated input → stored ticket, auto-classified when `auto-classify?`."
  [store input auto-classify?]
  (let [ticket (model/build-ticket input)
        ticket (if auto-classify? (classify-and-log! store ticket) ticket)]
    (store/put-ticket! store ticket)))

(defn import-tickets!
  "Parses and stores a file's valid records. Returns the import summary with
  the stored tickets under :tickets. Throws on unparseable files."
  [store fmt text auto-classify?]
  (let [{:keys [tickets summary]} (importers/import-text fmt text)
        tickets (if auto-classify?
                  (mapv #(classify-and-log! store %) tickets)
                  tickets)]
    (store/put-tickets! store tickets)
    (log/infof "import %s: %d total, %d ok, %d failed"
               (:format summary) (:total summary) (:successful summary) (:failed summary))
    (assoc summary :tickets tickets)))

(defn- manual-change?
  [ticket changes]
  (some (fn [k] (and (contains? changes k) (not= (get changes k) (get ticket k))))
        [:category :priority]))

(defn- apply-manual-update
  "Pure update step run inside the store's swap: the manual-override check
  sees the same ticket version that gets written."
  [ticket changes]
  (let [updated (model/apply-update ticket changes)]
    (if (manual-change? ticket changes)
      (assoc updated :classification {:category (:category updated)
                                      :priority (:priority updated)
                                      :confidence 1.0
                                      :reasoning "Manually set by an agent."
                                      :keywords []
                                      :classified_at (:updated_at updated)
                                      :manual_override true})
      updated)))

(defn update-ticket!
  "Applies a validated partial update. Changing category or priority by hand
  is recorded as a manual override and logged. Returns nil for unknown ids."
  [store id changes]
  (when-let [updated (store/update-ticket! store id #(apply-manual-update % changes))]
    (let [c (:classification updated)]
      ;; this update made the manual decision iff it stamped classified_at
      (when (and (:manual_override c) (= (:classified_at c) (:updated_at updated)))
        (log-decision! store id (-> (select-keys c [:category :priority :confidence :reasoning])
                                    (assoc :type "manual")))))
    updated))

(defn auto-classify!
  "Re-runs the classifier on a stored ticket. Returns
  {:status :ok :ticket t :classification c}, {:status :not-found} or
  {:status :manual-override} when a manual decision exists and `force?` is false.
  The override check happens inside the swap, so a concurrent manual PUT is
  never silently overwritten."
  [store id force?]
  (if-let [ticket (store/get-ticket store id)]
    (let [result (classifier/classify ticket)
          classification (assoc result :classified_at (model/now) :manual_override false)
          stored (store/update-ticket!
                  store id
                  (fn [t]
                    (if (and (get-in t [:classification :manual_override]) (not force?))
                      t
                      (assoc t
                             :category (:category result)
                             :priority (:priority result)
                             :classification classification))))]
      (cond
        (nil? stored) {:status :not-found}
        (identical? classification (:classification stored))
        (do (log-decision! store id (assoc result :type "auto"))
            {:status :ok :ticket stored :classification classification})
        :else {:status :manual-override :ticket stored}))
    {:status :not-found}))
