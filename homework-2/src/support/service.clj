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

(defn update-ticket!
  "Applies a validated partial update. Changing category or priority by hand
  is recorded as a manual override and logged. Returns nil for unknown ids."
  [store id changes]
  (when-let [before (store/get-ticket store id)]
    (let [manual? (manual-change? before changes)
          updated (store/update-ticket!
                   store id
                   (fn [t]
                     (cond-> (model/apply-update t changes)
                       manual? (as-> u (assoc u :classification
                                              {:category (:category u)
                                               :priority (:priority u)
                                               :confidence 1.0
                                               :reasoning "Manually set by an agent."
                                               :keywords []
                                               :classified_at (:updated_at u)
                                               :manual_override true})))))]
      (when (and updated manual?)
        (log-decision! store id (-> (:classification updated)
                                    (select-keys [:category :priority :confidence :reasoning])
                                    (assoc :type "manual"))))
      updated)))

(defn auto-classify!
  "Re-runs the classifier on a stored ticket. Returns
  {:status :ok :ticket t :classification c}, {:status :not-found} or
  {:status :manual-override} when a manual decision exists and `force?` is false."
  [store id force?]
  (if-let [ticket (store/get-ticket store id)]
    (if (and (get-in ticket [:classification :manual_override]) (not force?))
      {:status :manual-override :ticket ticket}
      (let [classified (classify-and-log! store ticket)
            stored (store/update-ticket! store id
                                         #(merge % (select-keys classified [:category :priority :classification])))]
        {:status :ok :ticket stored :classification (:classification stored)}))
    {:status :not-found}))
