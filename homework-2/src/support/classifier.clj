(ns support.classifier
  "Deterministic keyword classifier for category and priority.

  Each category has weighted keywords; multi-word phrases weigh more because
  they are more specific. The category with the highest total wins; ties go
  to the category listed first in `category-keywords`. Priority follows the
  rules from the spec, checked in order urgent → high → low, default medium."
  (:require [clojure.string :as str]))

(def category-keywords
  (array-map
   "account_access" {"login" 2 "log in" 3 "sign in" 3 "password" 3 "2fa" 3
                     "two-factor" 3 "locked out" 3 "account locked" 3
                     "can't access" 2 "cannot access" 2 "authentication" 2
                     "verification code" 3 "sso" 2 "username" 2}
   "bug_report" {"bug" 2 "steps to reproduce" 4 "reproduce" 3 "reproduction" 3
                 "expected behavior" 3 "actual behavior" 3 "regression" 3
                 "defect" 3}
   "technical_issue" {"error" 2 "crash" 2 "crashes" 2 "crashed" 2
                      "not working" 2 "doesn't work" 2 "timeout" 2 "freezes" 2
                      "slow" 1 "broken" 2 "fails" 2 "failed" 1 "exception" 2
                      "outage" 3 "production down" 3 "500" 1 "sync" 1}
   "billing_question" {"payment" 3 "invoice" 3 "refund" 3 "charge" 2
                       "charged" 3 "billing" 3 "subscription" 2 "credit card" 3
                       "receipt" 2 "pricing" 2 "overcharged" 3 "plan" 1}
   "feature_request" {"feature" 2 "enhancement" 3 "would be nice" 3
                      "add support" 3 "could you add" 3 "please add" 3
                      "integration with" 2 "wish" 2 "dark mode" 2 "export to" 2}))

(def priority-rules
  [["urgent" ["can't access" "cannot access" "critical" "production down" "security"]]
   ["high" ["important" "blocking" "asap"]]
   ["low" ["minor" "cosmetic" "suggestion"]]])

(def no-match-confidence 0.2)

(defn- normalize [s]
  (-> (str s) str/lower-case (str/replace #"[’‘]" "'")))

(defn- keyword-pattern [kw]
  ;; word boundaries only where the keyword starts/ends with a word char,
  ;; so "2fa" and "can't access" still match naturally
  (re-pattern (str (when (re-find #"^\w" kw) "\\b")
                   (java.util.regex.Pattern/quote kw)
                   (when (re-find #"\w$" kw) "\\b"))))

(def ^:private pattern (memoize keyword-pattern))

(defn- found? [text kw] (boolean (re-find (pattern kw) text)))

(defn- score-categories [text]
  (for [[category kws] category-keywords
        :let [hits (filterv #(found? text %) (keys kws))]
        :when (seq hits)]
    {:category category
     :score (reduce + (map kws hits))
     :hits hits}))

(defn- pick-priority [text]
  (or (some (fn [[priority kws]]
              (when-let [hits (seq (filter #(found? text %) kws))]
                {:priority priority :hits (vec hits)}))
            priority-rules)
      {:priority "medium" :hits []}))

(defn- round2 [x] (/ (Math/round (* 100.0 x)) 100.0))

(defn- confidence
  "Share of the winning category in all keyword weight, nudged up by how many
  distinct keywords matched. One unambiguous hit ≈ 0.85; ties ≈ 0.6."
  [winner scored]
  (let [total (reduce + (map :score scored))
        share (/ (:score winner) total)
        hits (min 4 (count (:hits winner)))]
    (round2 (min 1.0 (+ 0.3 (* 0.5 share) (* 0.05 hits))))))

(defn classify
  "Classifies a ticket (or any map with :subject and :description). Returns
  {:category :priority :confidence :reasoning :keywords}."
  [{:keys [subject description]}]
  (let [text (normalize (str subject "\n" description))
        scored (score-categories text)
        winner (when (seq scored)
                 ;; max-key keeps the last max; reverse so ties go to the first category
                 (apply max-key :score (reverse scored)))
        {:keys [priority hits]} (pick-priority text)
        category (:category winner "other")
        reasoning (str (if winner
                         (format "Category %s: matched %s (score %d%s)."
                                 category
                                 (str/join ", " (map #(str "'" % "'") (:hits winner)))
                                 (:score winner)
                                 (if (> (count scored) 1)
                                   (str "; other candidates: "
                                        (str/join ", " (for [s scored :when (not= s winner)]
                                                         (str (:category s) "=" (:score s)))))
                                   ""))
                         "No category keywords matched; defaulted to other.")
                       " "
                       (if (seq hits)
                         (format "Priority %s: matched %s." priority
                                 (str/join ", " (map #(str "'" % "'") hits)))
                         "Priority medium: no priority keywords (default)."))]
    {:category category
     :priority priority
     :confidence (if winner (confidence winner scored) no-match-confidence)
     :reasoning reasoning
     :keywords (vec (distinct (concat (:hits winner) hits)))}))
