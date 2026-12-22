import SwiftUI

struct SourceManageView: View {
    @EnvironmentObject private var core: SolisCoreService
    @State private var showImport = false
    @State private var importText = ""
    @State private var isWorking = false
    @State private var message: String?

    var body: some View {
        NavigationStack {
            List {
                if let message {
                    Text(message)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }

                ForEach(core.sources) { source in
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(source.name)
                                .font(.headline)
                            Text("\(source.sourceType) · \(source.api)")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                        Spacer()
                        Toggle("", isOn: Binding(
                            get: { source.enabled },
                            set: { _ in
                                Task {
                                    try? await core.toggleSource(source)
                                }
                            }
                        ))
                        .labelsHidden()
                    }
                    .swipeActions {
                        Button(role: .destructive) {
                            Task { try? await core.removeSource(source) }
                        } label: {
                            Label("删除", systemImage: "trash")
                        }
                    }
                }
            }
            .navigationTitle("订阅源")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showImport = true
                    } label: {
                        Image(systemName: "plus")
                    }
                }
            }
            .sheet(isPresented: $showImport) {
                NavigationStack {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("粘贴订阅链接或 JSON 内容")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        TextEditor(text: $importText)
                            .font(.system(.body, design: .monospaced))
                            .frame(minHeight: 180)
                            .overlay(RoundedRectangle(cornerRadius: 8).stroke(Color.secondary.opacity(0.3)))
                        Spacer()
                    }
                    .padding()
                    .navigationTitle("导入订阅")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("取消") { showImport = false }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            Button("导入") {
                                Task { await doImport() }
                            }
                            .disabled(importText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isWorking)
                        }
                    }
                }
            }
            .overlay {
                if isWorking { ProgressView() }
            }
        }
    }

    private func doImport() async {
        isWorking = true
        defer { isWorking = false }
        do {
            try await core.importSubscription(importText)
            message = "导入成功"
            importText = ""
            showImport = false
        } catch {
            message = "导入失败：\(error.localizedDescription)"
        }
    }
}
