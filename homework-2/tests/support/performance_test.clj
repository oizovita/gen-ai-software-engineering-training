(ns support.performance-test
  "Benchmarks with generous ceilings so they stay stable on slow CI machines.
  Each test prints its measured time; TESTING_GUIDE.md records typical values."
  (:require [clojure.test :refer [deftest is]]
            [support.classifier :as classifier]
            [support.http-client :as http :refer [with-server]]
            [support.importers :as importers]
            [support.model :as model]
            [support.service :as service]
            [support.store :as store]
            [support.test-helpers :refer [fixture valid-ticket]]))

(defmacro timed
  "Evaluates body, prints and returns elapsed milliseconds."
  [label & body]
  `(let [start# (System/nanoTime)]
     ~@body
     (let [ms# (/ (- (System/nanoTime) start#) 1e6)]
       (println (format "  [perf] %-40s %8.1f ms" ~label ms#))
       ms#)))

(defn- ticket [i]
  (valid-ticket {:customer_id (str "C-" i)
                 :subject (str "Ticket " i)
                 :description (rand-nth ["My invoice is wrong, please refund" "The app crashes with an error"
                                         "I cannot log in, password reset fails" "Would be nice to have dark mode"])}))

(deftest create-1000-tickets
  (let [s (store/create-store)
        ms (timed "create 1000 tickets (auto-classify on)"
                  (dotimes [i 1000] (service/create-ticket! s (ticket i) true)))]
    (is (= 1000 (count (store/list-tickets s {}))))
    (is (< ms 3000))))

(deftest import-sample-files
  (doseq [[fmt file n] [[:csv "sample_tickets.csv" 50] [:json "sample_tickets.json" 20] [:xml "sample_tickets.xml" 30]]]
    (let [text (fixture file)
          result (atom nil)
          ms (timed (str "import " file)
                    (reset! result (service/import-tickets! (store/create-store) fmt text true)))]
      (is (= n (:successful @result)))
      (is (< ms 1000) file))))

(deftest classify-1000-tickets
  (let [tickets (mapv ticket (range 1000))
        results (atom nil)
        ms (timed "classify 1000 tickets" (reset! results (mapv classifier/classify tickets)))]
    (is (= 1000 (count @results)))
    (is (< ms 1500))))

(deftest filter-10k-tickets
  (let [s (store/create-store)
        categories ["account_access" "technical_issue" "billing_question" "feature_request" "bug_report" "other"]]
    (store/put-tickets! s (for [i (range 10000)]
                            (assoc (model/build-ticket (ticket i))
                                   :category (categories (mod i 6))
                                   :priority (["urgent" "high" "medium" "low"] (mod i 4)))))
    (let [ms (timed "10 filtered queries over 10k tickets"
                    (dotimes [_ 10]
                      (store/list-tickets s {:category "billing_question" :priority "high" :q "ticket"})))]
      (is (< (/ ms 10) 300) "average per query"))))

(deftest concurrent-http-requests
  (with-server
    (fn [base]
      (let [responses (atom nil)
            ms (timed "100 concurrent HTTP requests"
                      (reset! responses
                              (->> (range 100)
                                   (mapv (fn [i]
                                           (future (if (even? i)
                                                     (http/request :post (str base "/tickets") (ticket i))
                                                     (http/request :get (str base "/tickets"))))))
                                   (mapv deref))))]
        (is (every? #(#{200 201} (:status %)) @responses))
        (is (< ms 10000))))))
