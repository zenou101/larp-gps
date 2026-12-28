import Foundation

/// Where the project lives, and its licence, which is part of the app so that it can be read offline.
enum Project {
    static let source = "https://github.com/zenou101/larp-gps"
    static let bug = source + "/issues/new?template=bug_report.yml"
    static let idea = source + "/issues/new?template=feature_request.yml"
    static let contribute = source + "/blob/main/CONTRIBUTING.md"

    static var licence: String {
        guard let file = Bundle.main.url(forResource: "LICENSE", withExtension: "txt"), let text = try? String(contentsOf: file, encoding: .utf8) else { return "MIT License. See " + source }
        return text
    }
}
