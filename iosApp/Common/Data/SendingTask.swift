import BackgroundTasks

/// Asks iOS to start the app when there is a network, so that it can send what waits (spec 002, FR-3). When it comes, iOS decides.
enum SendingTask {
    /// Needs a network, but often waits for a charger.
    static let withNetwork = "com.jobhunter2.app.sending"
    /// Comes more often, and nobody promises a network.
    static let soon = "com.jobhunter2.app.refresh"

    /// The same request again takes the place of the old one. The simulator refuses all of them.
    static func schedule() {
        let sending = BGProcessingTaskRequest(identifier: withNetwork)
        sending.requiresNetworkConnectivity = true
        try? BGTaskScheduler.shared.submit(sending)
        try? BGTaskScheduler.shared.submit(BGAppRefreshTaskRequest(identifier: soon))
    }

    /// The work of the task. False means that something is left, and another try makes sense.
    static func run(_ client: PhoneClient) async -> Bool { await (try? client.sendWaiting()) ?? false }
}
