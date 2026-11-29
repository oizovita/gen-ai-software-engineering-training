(ns support.categorization-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [support.classifier :as classifier]
            [support.model :as model]
            [support.service :as service]
            [support.store :as store]
            [support.test-helpers :refer [valid-ticket]]))

(defn- classify [subject description]
  (classifier/classify {:subject subject :description description}))

(deftest account-access-issues
  (let [r (classify "Locked out" "I forgot my password and the 2FA code never arrives")]
    (is (= "account_access" (:category r)))
    (is (= #{"locked out" "password" "2fa"} (set (:keywords r))))))

(deftest technical-issues
  (is (= "technical_issue" (:category (classify "App crashes" "The app crashes with an error on startup")))))

(deftest billing-questions
  (is (= "billing_question" (:category (classify "Invoice" "I was charged twice, please refund the payment")))))

(deftest feature-requests
  (is (= "feature_request" (:category (classify "Idea" "It would be nice to have dark mode, please add support for it")))))

(deftest bug-reports-win-over-generic-technical-issues
  (let [r (classify "Export crash" "Steps to reproduce: click export. Expected behavior: a file. Actual behavior: crash.")]
    (is (= "bug_report" (:category r)))
    (is (str/includes? (:reasoning r) "other candidates: technical_issue"))))

(deftest unmatched-text-falls-back-to-other
  (let [r (classify "Hello" "Just wanted to say thank you to the whole team")]
    (is (= "other" (:category r)))
    (is (= "medium" (:priority r)))
    (is (= classifier/no-match-confidence (:confidence r)))
    (is (= [] (:keywords r)))))

(deftest urgent-priority-rules
  (doseq [phrase ["can't access" "can’t access" "cannot access" "critical" "production down" "security"]]
    (is (= "urgent" (:priority (classify "Help" (str "This is about " phrase " on our side")))) phrase)))

(deftest high-and-low-priority-rules-and-precedence
  (doseq [phrase ["important" "blocking" "ASAP"]]
    (is (= "high" (:priority (classify "Note" (str "This is " phrase " for us today")))) phrase))
  (doseq [phrase ["minor" "cosmetic" "suggestion"]]
    (is (= "low" (:priority (classify "Note" (str "Just a " phrase " about the layout")))) phrase))
  (testing "urgent beats low when both appear"
    (is (= "urgent" (:priority (classify "Minor?" "A minor typo, but also a security hole"))))))

(deftest confidence-reasoning-and-word-boundaries
  (let [strong (classify "Billing" "invoice payment refund charged")
        tie (classify "Mixed" "password invoice")]
    (is (<= 0.0 (:confidence tie) (:confidence strong) 1.0))
    (is (< (:confidence tie) 0.7) "a tie between categories lowers confidence")
    (is (= "account_access" (:category tie)) "ties go to the first category in the table")
    (is (str/includes? (:reasoning strong) "Priority medium")))
  (testing "keywords match whole words only"
    (is (= "other" (:category (classify "Planet" "We discussed the planetary bloginfo at length"))))))

(deftest manual-override-is-protected-and-every-decision-logged
  (let [s (store/create-store)
        t (service/create-ticket! s (valid-ticket {:description "My invoice is wrong, please refund"}) true)
        id (:id t)]
    (is (= "billing_question" (:category t)))
    (service/update-ticket! s id {:category "other" :priority "low"})
    (is (true? (get-in (store/get-ticket s id) [:classification :manual_override])))
    (is (= :manual-override (:status (service/auto-classify! s id false))))
    (is (= "other" (:category (store/get-ticket s id))) "manual decision survives without force")
    (let [{:keys [status ticket]} (service/auto-classify! s id true)]
      (is (= :ok status))
      (is (= "billing_question" (:category ticket))))
    (is (= ["auto" "manual" "auto"] (map :type (store/get-log s id))))
    (is (every? :at (store/get-log s id)))
    (testing "updating unrelated fields is not a manual classification"
      (service/update-ticket! s id {:assigned_to "agent.kim"})
      (is (= 3 (count (store/get-log s id)))))
    (is (= :not-found (:status (service/auto-classify! s "missing" false))))
    (is (nil? (service/update-ticket! s "missing" {:priority "low"})))
    (is (some? (model/now)))))
