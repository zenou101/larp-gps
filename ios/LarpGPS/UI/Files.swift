import SwiftUI
import UniformTypeIdentifiers

/// A text file the user saves with the system's file picker.
struct PlainFile: FileDocument {
    static let readableContentTypes: [UTType] = [.json, .plainText]
    var text: String
    init(text: String) { self.text = text }
    init(configuration: ReadConfiguration) throws { text = String(decoding: configuration.file.regularFileContents ?? Data(), as: UTF8.self) }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: Data(text.utf8)) }
}

/// Export and import of saved places, offered in the Library and in Settings.
private struct PlaceFiles: ViewModifier {
    @Environment(AppModel.self) private var app
    @Binding var importing: Bool
    @Binding var exporting: Bool

    func body(content: Content) -> some View {
        content
            .fileImporter(isPresented: $importing, allowedContentTypes: [.json, .plainText]) { result in
                guard case let .success(url) = result else { return }
                let scoped = url.startAccessingSecurityScopedResource()
                defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
                guard size <= 4 * 1024 * 1024, let data = try? Data(contentsOf: url) else { app.toast = "Import failed. The file is too large or could not be read."; return }
                app.importPlaces(data)
            }
            .fileExporter(isPresented: $exporting, document: exporting ? PlainFile(text: Backup.write(app.places)) : nil, contentType: .json, defaultFilename: "larpgps-saved") { result in
                if case .success = result { app.toast = "Saved places exported" } else { app.toast = "Export failed. The file could not be written." }
            }
    }
}

extension View {
    func placeFiles(importing: Binding<Bool>, exporting: Binding<Bool>) -> some View { modifier(PlaceFiles(importing: importing, exporting: exporting)) }
}
