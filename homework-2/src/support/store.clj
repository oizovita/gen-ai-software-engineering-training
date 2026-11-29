(ns support.store
  "In-memory ticket repository backed by a single atom. All writes are
  `swap!`s, so concurrent requests never lose updates.

  State shape: {:tickets {id ticket} :log {id [decision ...]}}"
  (:require [clojure.string :as str]))

(defn create-store [] (atom {:tickets {} :log {}}))

(defn get-ticket [store id] (get-in @store [:tickets id]))

(defn put-ticket! [store ticket]
  (swap! store assoc-in [:tickets (:id ticket)] ticket)
  ticket)

(defn put-tickets! [store tickets]
  (swap! store update :tickets into (map (juxt :id identity)) tickets)
  tickets)

(defn update-ticket!
  "Applies `f` to the stored ticket atomically. Returns the new ticket, or nil
  when the id is unknown."
  [store id f]
  (let [[old new] (swap-vals! store (fn [s]
                                      (if (get-in s [:tickets id])
                                        (update-in s [:tickets id] f)
                                        s)))]
    (when (get-in old [:tickets id])
      (get-in new [:tickets id]))))

(defn delete-ticket!
  "Removes the ticket and its classification log. Returns true if it existed."
  [store id]
  (let [[old _] (swap-vals! store #(-> % (update :tickets dissoc id) (update :log dissoc id)))]
    (contains? (:tickets old) id)))

(def filter-keys [:category :priority :status :assigned_to :customer_id])

(defn- matches-query? [q ticket]
  (let [q (str/lower-case q)]
    (or (str/includes? (str/lower-case (:subject ticket "")) q)
        (str/includes? (str/lower-case (:description ticket "")) q))))

(defn list-tickets
  "Tickets matching every given filter (exact match on `filter-keys`,
  case-insensitive substring on :q), newest first."
  [store filters]
  (let [exact (select-keys filters filter-keys)
        q (some-> (:q filters) str/trim not-empty)]
    (->> (vals (:tickets @store))
         (filter (fn [t] (every? (fn [[k v]] (= v (get t k))) exact)))
         (filter (fn [t] (or (nil? q) (matches-query? q t))))
         (sort-by (juxt :created_at :id) #(compare %2 %1))
         vec)))

(defn append-log! [store id entry]
  (swap! store update-in [:log id] (fnil conj []) entry)
  entry)

(defn get-log [store id] (get-in @store [:log id] []))
