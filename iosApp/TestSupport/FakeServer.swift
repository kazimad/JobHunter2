import Foundation
import Network

/// The server of JobHunter2 in the memory of a test. It speaks HTTP on this Mac, so the app uses its real network code. It knows only what
/// the screens need, and it decides nothing: a test says what the answer is.
final class FakeServer: @unchecked Sendable {
    struct Request: Sendable {
        let method: String
        let path: String
        /// The names are in lower case.
        let headers: [String: String]
        let body: Data

        var json: [String: Any] { (try? JSONSerialization.jsonObject(with: body)) as? [String: Any] ?? [:] }
    }

    typealias Answer = (status: Int, json: Any?, headers: [String: String])

    /// Whose token of Google is whose session.
    static let session = "session-of-anna"
    static let owner = "anna"

    private let queue = DispatchQueue(label: "fake server")
    private var listener: NWListener?
    private var gone: DispatchSemaphore?
    private var log: [Request] = []
    private var vacancies: [(id: String, json: [String: Any])] = []
    private var keys: [String: String] = [:]
    private var profile: [String: Any]?
    /// What a new vacancy becomes, and after how many questions.
    private var result: [String: Any] = FakeServer.clarify
    private var questionsUntilDone = 1
    private var left: [String: Int] = [:]
    private var special: ((Request) -> Answer?)?
    private(set) var port: UInt16 = 0

    var url: String { "http://127.0.0.1:\(port)" }

    /// The same port again brings the server back after `stop`. It can be busy for a moment, so there are more tries than one.
    func start(port wanted: UInt16 = 0) throws {
        for _ in 1 ... 10 {
            if listen(on: wanted) { return }
            Thread.sleep(forTimeInterval: 0.3)
        }
        throw CocoaError(.featureUnsupported)
    }

    private func listen(on wanted: UInt16) -> Bool {
        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: NWEndpoint.Port(rawValue: wanted) ?? .any)
        guard let listener = try? NWListener(using: parameters) else { return false }
        let answered = DispatchSemaphore(value: 0)
        let gone = DispatchSemaphore(value: 0)
        listener.stateUpdateHandler = { state in
            switch state {
            case .ready, .waiting, .failed: answered.signal()
            case .cancelled: gone.signal()
            default: break
            }
        }
        listener.newConnectionHandler = { [weak self] connection in
            guard let self else { return }
            connection.start(queue: queue)
            receive(connection, Data())
        }
        listener.start(queue: queue)
        guard answered.wait(timeout: .now() + 5) == .success, case .ready = listener.state, let port = listener.port else {
            listener.cancel()
            return false
        }
        self.port = port.rawValue
        self.listener = listener
        self.gone = gone
        return true
    }

    /// The phone has no server any more, as in a tunnel. Afterwards the port is free.
    func stop() {
        guard let listener else { return }
        listener.cancel()
        _ = gone?.wait(timeout: .now() + 5)
        self.listener = nil
    }

    // MARK: What a test says and asks

    var requests: [Request] { queue.sync { log } }

    func requests(_ method: String, _ path: String) -> [Request] { requests.filter { $0.method == method && $0.path == path } }

    func add(_ id: String, _ vacancy: [String: Any]) { queue.sync { insert(id, vacancy) } }

    func vacancy(_ id: String) -> [String: Any]? { queue.sync { find(id) } }

    /// The server has something new about a vacancy. Nil takes a field away.
    func change(_ id: String, _ news: [String: Any?]) {
        queue.sync {
            update(id) { vacancy in
                for (name, value) in news { vacancy[name] = value }
            }
        }
    }

    var ids: [String] { queue.sync { vacancies.map(\.id) } }

    func remove(_ id: String) { queue.sync { vacancies.removeAll { $0.id == id } } }

    func save(criteria: [String: Any]? = nil, cv: String? = nil) {
        queue.sync {
            profile = ["updated_at": Self.now].merging(["criteria": criteria as Any?, "cv": cv].compactMapValues { $0 }) { $1 }
        }
    }

    var savedProfile: [String: Any]? { queue.sync { profile } }

    func answerNew(_ vacancy: [String: Any], afterQuestions: Int = 1) {
        queue.sync {
            result = vacancy
            questionsUntilDone = afterQuestions
        }
    }

    /// Answers before everything else. Nil means the usual answer.
    func answer(_ special: ((Request) -> Answer?)?) { queue.sync { self.special = special } }

    // MARK: The answers

    private func answer(_ request: Request) -> Answer {
        log.append(request)
        if let answer = special?(request) { return answer }
        let path = request.path.split(separator: "/").map(String.init)
        if path.first == "jobs" { return (200, Data(Self.page(path.last ?? "").utf8), ["Content-Type": "text/html"]) }
        if path.first == "sign-in" { return signIn(path, request) }
        guard let session = request.headers["authorization"]?.dropFirst("Bearer ".count), session.hasPrefix("session-of-") else {
            return error(401, "unauthorized")
        }
        switch (request.method, path.first ?? "", path.count) {
        case ("POST", "sign-out", _): return (204, nil, [:])
        case ("GET", "applications", 1):
            for id in left.keys { goOn(id) }
            return (200, ["applications": vacancies.map(summary)], [:])
        case ("PATCH", "applications", 2): return patch(path[1], request.json)
        case ("GET", "profile", _): return profile.map { (200, $0, [:]) } ?? error(404, "not_found")
        case ("PUT", "profile", _): return save(request.json)
        case ("DELETE", "profile", _):
            vacancies = []
            profile = nil
            return (204, nil, [:])
        case ("POST", "vacancies", 1): return create(request)
        case ("GET", "vacancies", 2): return show(path[1])
        case ("PUT", "vacancies", 3): return replace(path[1], request.json["text"] as? String ?? "")
        case ("POST", "vacancies", 3):
            update(path[1]) { $0["cv_match"] = ["status": "processing"] }
            return (202, nil, [:])
        case ("DELETE", "vacancies", 2):
            vacancies.removeAll { $0.id == path[1] }
            return (204, nil, [:])
        default: return error(404, "not_found")
        }
    }

    private func signIn(_ path: [String], _ request: Request) -> Answer {
        if path.count == 2 { return (200, ["nonce": "number-for-google"], [:]) }
        let person = request.json["id_token"] as? String ?? ""
        return (200, ["session": "session-of-\(person)", "account_id": person], [:])
    }

    private func create(_ request: Request) -> Answer {
        let key = request.headers["idempotency-key"] ?? ""
        if let id = keys[key] { return (202, ["id": id], [:]) }
        let text = request.json["text"] as? String ?? ""
        // A short text with a link is a link (spec 002, FR-2).
        if text.count < 200, !text.contains("http") { return error(400, "text_too_short") }
        let id = "vacancy-\(vacancies.count + 1)"
        keys[key] = id
        insert(id, processing(text))
        left[id] = questionsUntilDone
        return (202, ["id": id], [:])
    }

    private func replace(_ id: String, _ text: String) -> Answer {
        guard find(id) != nil else { return error(404, "not_found") }
        if text.count < 200 { return error(400, "text_too_short") }
        let application = find(id)?["application"]
        update(id) {
            $0 = self.processing(text)
            $0["id"] = id
            $0["application"] = application
        }
        left[id] = questionsUntilDone
        return (202, ["id": id], [:])
    }

    private func processing(_ text: String) -> [String: Any] {
        let link = text.split(whereSeparator: \.isWhitespace).first { $0.hasPrefix("http") }.map(String.init)
        return ["status": "processing", "text": text].merging(link.map { ["source_url": $0] } ?? [:]) { $1 }
    }

    private func show(_ id: String) -> Answer {
        goOn(id)
        return find(id).map { (200, $0, [:]) } ?? error(404, "not_found")
    }

    /// The analysis is ready after some questions about it.
    private func goOn(_ id: String) {
        guard let count = left[id] else { return }
        if count > 0 { return left[id] = count - 1 }
        left[id] = nil
        update(id) { $0.merge(self.result) { $1 } }
    }

    private func patch(_ id: String, _ change: [String: Any]) -> Answer {
        update(id) { vacancy in
            var application = vacancy["application"] as? [String: Any] ?? [:]
            if let status = change["status"], !(status is NSNull) {
                application["status"] = status
                application["status_changed_at"] = Self.now
            }
            for name in ["next_step_on", "note"] {
                if let value = change[name] { application[name] = value is NSNull ? nil : value }
            }
            vacancy["application"] = application
        }
        return find(id).map { (200, $0["application"], [:]) } ?? error(404, "not_found")
    }

    private func save(_ change: [String: Any]) -> Answer {
        var saved = profile ?? [:]
        saved["updated_at"] = Self.now
        if let criteria = change["criteria"], !(criteria is NSNull) { saved["criteria"] = criteria }
        var answer: [String: Any] = change["criteria"] is [String: Any] ? ["changed_verdicts": vacancies.count] : [:]
        if let cv = change["cv"] {
            let text = cv as? String
            // The real server finds more. These two are enough here.
            let contacts = [("phone", "+48 600 100 200"), ("email", "anna@example.com")].filter { text?.contains($0.1) == true }
            saved["cv"] = contacts.reduce(text) { $0?.replacingOccurrences(of: $1.1, with: "[\($1.0)]") }
            answer["removed_from_cv"] = contacts.map(\.0)
        }
        profile = saved
        return (200, saved.merging(answer) { $1 }, [:])
    }

    private func summary(_ row: (id: String, json: [String: Any])) -> [String: Any] {
        var vacancy = row.json.filter { ["status", "verdict", "reason", "title", "company", "source_url", "analyzed_at"].contains($0.key) }
        vacancy["created_at"] = row.json["created_at"] ?? Self.now
        vacancy["stop_count"] = (row.json["stop_factors"] as? [Any])?.count ?? 0
        return ["id": row.id, "application": row.json["application"] ?? [:], "vacancy": vacancy]
    }

    private func insert(_ id: String, _ vacancy: [String: Any]) {
        var vacancy = vacancy
        vacancy["id"] = id
        vacancy["created_at"] = vacancy["created_at"] ?? Self.now
        vacancy["application"] = vacancy["application"] ?? ["status": "deciding", "status_changed_at": Self.now]
        vacancies.append((id, vacancy))
    }

    private func find(_ id: String) -> [String: Any]? { vacancies.first { $0.id == id }?.json }

    private func update(_ id: String, _ change: (inout [String: Any]) -> Void) {
        guard let index = vacancies.firstIndex(where: { $0.id == id }) else { return }
        change(&vacancies[index].json)
    }

    private func error(_ status: Int, _ code: String) -> Answer { (status, ["code": code, "request_id": "request-1"], [:]) }

    // MARK: HTTP

    private func receive(_ connection: NWConnection, _ before: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 1 << 20) { [weak self] data, _, isDone, error in
            guard let self else { return }
            let all = before + (data ?? Data())
            if let request = Self.parse(all) {
                send(answer(request), connection)
            } else if isDone || error != nil {
                connection.cancel()
            } else {
                receive(connection, all)
            }
        }
    }

    /// Nil when something is still on its way.
    private static func parse(_ data: Data) -> Request? {
        guard let end = data.range(of: Data("\r\n\r\n".utf8)) else { return nil }
        let lines = String(decoding: data[..<end.lowerBound], as: UTF8.self).components(separatedBy: "\r\n")
        let first = lines[0].split(separator: " ")
        guard first.count == 3 else { return nil }
        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { continue }
            headers[line[..<colon].lowercased()] = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
        }
        let body = data[end.upperBound...]
        guard body.count >= Int(headers["content-length"] ?? "0") ?? 0 else { return nil }
        return Request(method: String(first[0]), path: String(first[1]), headers: headers, body: Data(body))
    }

    private func send(_ answer: Answer, _ connection: NWConnection) {
        let body = answer.json as? Data
            ?? answer.json.flatMap { try? JSONSerialization.data(withJSONObject: $0, options: .fragmentsAllowed) } ?? Data()
        var head = "HTTP/1.1 \(answer.status) Answer\r\nContent-Length: \(body.count)\r\nConnection: close\r\n"
        if answer.json != nil, !(answer.json is Data) { head += "Content-Type: application/json\r\n" }
        for (name, value) in answer.headers { head += "\(name): \(value)\r\n" }
        connection.send(content: Data((head + "\r\n").utf8) + body, completion: .contentProcessed { _ in connection.cancel() })
    }
}

/// Ready vacancies.
extension FakeServer {
    static var now: String { time(0) }

    static func time(_ seconds: TimeInterval) -> String { (Date.now + seconds).formatted(.iso8601) }

    static func day(_ days: Int) -> String {
        let day = Calendar.current.date(byAdding: .day, value: days, to: .now)!
        let parts = Calendar(identifier: .gregorian).dateComponents([.year, .month, .day], from: day)
        return String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
    }

    static let text = """
    Senior Android Developer at Nordic Pay. We build a payment app for small shops in Europe. You work remotely from Poland, on a B2B \
    contract, 40 hours a week. You need five years with Kotlin and Jetpack Compose. Experience with Kotlin Multiplatform is a plus.
    """

    /// A vacancy in a browser. The page "long" is one word with more than a vacancy can have, so small that a menu has a place.
    static func page(_ name: String) -> String {
        let body = name == "long" ? String(repeating: "a", count: 40001) : text
        return """
        <html><head><title>Android at Nordic Pay</title><meta name="viewport" content="width=device-width"></head>\
        <body><h1 style="overflow-wrap: anywhere; font-size: \(name == "long" ? "2px" : "2em")">\(body)</h1></body></html>
        """
    }

    static func application(_ status: String, step: String? = nil, note: String? = nil) -> [String: Any] {
        ["status": status, "status_changed_at": now].merging(["next_step_on": step, "note": note].compactMapValues { $0 }) { $1 }
    }

    static var facts: [String: Any] {
        [
            "work_mode": ["value": "remote", "quote": "You work remotely from Poland"],
            "region": ["value": "poland", "quote": "remotely from Poland"],
            "contract": ["value": ["b2b"], "quote": "on a B2B contract"],
            "polish": ["value": "not_stated"],
            "english": ["value": "b2", "quote": "good English", "unverified": true],
            "workload": ["value": "full_time", "hours_min": 40, "hours_max": 40, "quote": "40 hours a week"],
            "rate": ["value": "not_stated"],
            "exclusivity": ["value": "not_stated"],
        ]
    }

    private static var base: [String: Any] {
        [
            "status": "done", "title": "Senior Android Developer", "company": "Nordic Pay", "facts": facts, "text": text,
            "source_url": "https://jobs.example.com/android", "analyzed_at": now,
        ]
    }

    static var clarify: [String: Any] {
        base.merging([
            "verdict": "clarify", "stop_factors": [Any](), "questions": ["rate", "exclusivity"],
            "cv_match": ["status": "not_started", "reason": "no_cv"],
        ]) { $1 }
    }

    static var stop: [String: Any] {
        base.merging([
            "verdict": "stop", "company": "Bank Example", "questions": ["rate"],
            "stop_factors": [["field": "work_mode", "criterion": ["hybrid"]], ["field": "workload", "criterion": ["20"]]],
            "cv_match": ["status": "not_started", "reason": "stop_factor"],
        ]) { $1 }
    }

    static var fit: [String: Any] {
        base.merging([
            "verdict": "fit", "stop_factors": [Any](), "questions": [Any](),
            "cv_match": ["status": "done", "matched_at": now, "requirements": [
                ["importance": "must", "answer": "have", "vacancy_quote": "five years with Kotlin", "cv_quote": "Kotlin since 2017"],
                ["importance": "must", "answer": "partial", "vacancy_quote": "Jetpack Compose", "cv_quote": "Compose in one app"],
                ["importance": "must", "answer": "missing", "vacancy_quote": "payments"],
                ["importance": "nice", "answer": "have", "vacancy_quote": "Kotlin Multiplatform", "cv_quote": "KMP library",
                 "vacancy_phrase": "Experience with Kotlin Multiplatform is a plus"],
            ]],
        ]) { $1 }
    }

    static var blocked: [String: Any] {
        ["status": "page_unavailable", "reason": "blocked", "source_url": "https://jobs.example.com/android"]
    }

    static var criteria: [String: Any] {
        [
            "work_modes": ["remote", "hybrid"], "contracts": ["b2b"], "polish": "up_to_b1", "english": "b2", "max_hours_per_week": 40,
            "min_rate": ["amount": 130, "currency": "PLN", "period": "hour"], "needs_parallel_work": true,
        ]
    }
}
