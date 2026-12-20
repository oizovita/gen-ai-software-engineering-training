(ns support.main
  (:require [clojure.tools.logging :as log]
            [ring.adapter.jetty :as jetty]
            [support.handler :as handler]
            [support.store :as store])
  (:gen-class))

(defn start
  "Starts Jetty and returns the server. `port` 0 picks a free port."
  [{:keys [port store] :or {port 3000}}]
  (jetty/run-jetty (handler/app {:store (or store (store/create-store))})
                   {:port port :join? false}))

(defn port-of [server]
  (.getLocalPort (first (.getConnectors server))))

(defn -main [& _]
  (let [port (parse-long (or (System/getenv "PORT") "3000"))
        server (start {:port port})]
    (log/infof "Support ticket API listening on http://localhost:%d" (port-of server))
    (.join server)))
