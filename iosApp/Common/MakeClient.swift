import Foundation
import Phone

extension PhoneClient {
    /// One for a process.
    static func make(isWindow: Bool, google: any App.domain.account.GoogleAccounts, notice: StepNotification) -> PhoneClient {
        // The monitor needs a moment for its first answer.
        let network = PhoneNetwork.shared
        return PhoneClient(
            serverUrl: Settings.serverURL,
            groupFolder: Settings.folder,
            isWindow: isWindow,
            vault: SessionKeychain(),
            google: google,
            stepNotice: notice,
            isOnline: { network.isOnline },
            scheduleSending: { SendingTask.schedule() },
            scheduleReminders: { notice.plan($0) }
        )
    }
}
