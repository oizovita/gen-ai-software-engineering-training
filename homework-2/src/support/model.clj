(ns support.model
  "Ticket schema, validation and construction. Every entry point (HTTP create,
  update and the CSV/JSON/XML importers) goes through this namespace, so the
  rules live in exactly one place."
  (:require [clojure.string :as str]
            [malli.core :as m]
            [malli.error :as me]
            [malli.util :as mu])
  (:import (java.time Instant)
           (java.time.format DateTimeParseException)
           (java.util UUID)))

(def categories ["account_access" "technical_issue" "billing_question"
                 "feature_request" "bug_report" "other"])
(def priorities ["urgent" "high" "medium" "low"])
(def statuses ["new" "in_progress" "waiting_customer" "resolved" "closed"])
(def sources ["web_form" "email" "api" "chat" "phone"])
(def device-types ["desktop" "mobile" "tablet"])

(def ^:private email-re #"^[^\s@]+@[^\s@]+\.[^\s@]+$")

(defn- iso-instant? [s]
  (and (string? s)
       (try (Instant/parse s) true
            (catch DateTimeParseException _ false))))

(def Email
  [:and :string [:re {:error/message "must be a valid email address"} email-re]])

(def Timestamp
  [:fn {:error/message "must be an ISO-8601 UTC timestamp, e.g. 2024-01-31T10:00:00Z"} iso-instant?])

(defn- enum [values]
  (into [:enum {:error/message (str "must be one of: " (str/join ", " values))}] values))

(def Metadata
  [:map
   [:source {:optional true} (enum sources)]
   [:browser {:optional true} [:maybe :string]]
   [:device_type {:optional true} (enum device-types)]])

(def TicketInput
  "Fields a client may supply. Server-owned fields (id, timestamps on update,
  classification) are added by `build-ticket` / `apply-update`."
  [:map
   [:customer_id [:string {:min 1 :error/message "is required"}]]
   [:customer_email Email]
   [:customer_name [:string {:min 1 :error/message "is required"}]]
   [:subject [:string {:min 1 :max 200 :error/message "must be 1-200 characters"}]]
   [:description [:string {:min 10 :max 2000 :error/message "must be 10-2000 characters"}]]
   [:category {:optional true} (enum categories)]
   [:priority {:optional true} (enum priorities)]
   [:status {:optional true} (enum statuses)]
   [:created_at {:optional true} Timestamp]
   [:updated_at {:optional true} Timestamp]
   [:resolved_at {:optional true} [:maybe Timestamp]]
   [:assigned_to {:optional true} [:maybe :string]]
   [:tags {:optional true} [:sequential :string]]
   [:metadata {:optional true} Metadata]])

(def TicketUpdate
  "PUT is a partial update: every field is optional, but the ones present must
  satisfy the same rules as on create."
  (-> TicketInput
      (mu/optional-keys)
      (mu/dissoc :created_at)
      (mu/dissoc :updated_at)))

(def input-keys (mapv first (m/children TicketInput)))
(def updatable-keys (mapv first (m/children TicketUpdate)))

(defn- flatten-errors
  "Turns malli's nested humanized map into [{:field \"metadata.source\" :message ...}]."
  ([humanized] (flatten-errors humanized nil))
  ([humanized prefix]
   (vec
    (mapcat (fn [[k v]]
              (let [field (str prefix (if (keyword? k) (name k) k))]
                (cond
                  (map? v) (flatten-errors v (str field "."))
                  (and (sequential? v) (every? string? v))
                  [{:field field :message (first v)}]
                  ;; [:sequential :string] reports per-index errors as a vector
                  (sequential? v)
                  (keep-indexed (fn [i e] (when e {:field (str field "[" i "]") :message (if (sequential? e) (first e) (str e))})) v)
                  :else [{:field field :message (str v)}])))
            humanized))))

(defn- missing-key-errors
  "Malli reports a missing required key as 'missing required key'; reword it
  to read naturally in an API response."
  [errors]
  (mapv #(if (= "missing required key" (:message %)) (assoc % :message "is required") %) errors))

(defn validate
  "Returns nil when `data` is valid against `schema`, otherwise a vector of
  {:field :message} maps sorted by field name."
  [schema data]
  (when-let [explanation (m/explain schema data)]
    (->> (me/humanize explanation)
         flatten-errors
         missing-key-errors
         (sort-by :field)
         vec)))

(defn now [] (str (Instant/now)))

(defn build-ticket
  "Creates a full ticket from validated input, applying defaults."
  [input]
  (let [ts (now)
        created (or (:created_at input) ts)]
    (merge {:category "other"
            :priority "medium"
            :status "new"
            :resolved_at nil
            :assigned_to nil
            :tags []
            :metadata {}
            :classification nil}
           (select-keys input input-keys)
           {:id (str (UUID/randomUUID))
            :created_at created
            :updated_at (or (:updated_at input) created)})))

(defn apply-update
  "Merges a validated partial update into an existing ticket. Moving a ticket
  into resolved/closed stamps resolved_at unless the client sent one."
  [ticket changes]
  (let [changes (select-keys changes updatable-keys)
        merged (merge ticket
                      (cond-> changes
                        (:metadata changes) (update :metadata #(merge (:metadata ticket) %)))
                      {:updated_at (now)})
        resolving? (and (#{"resolved" "closed"} (:status changes))
                        (not (contains? changes :resolved_at))
                        (nil? (:resolved_at ticket)))]
    (cond-> merged
      resolving? (assoc :resolved_at (:updated_at merged)))))
