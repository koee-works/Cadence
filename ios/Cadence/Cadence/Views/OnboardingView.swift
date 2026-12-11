import SwiftUI

struct OnboardingView: View {
    @Environment(\.colorScheme) private var colorScheme
    let store: CadenceStore
    @State private var selectedPack: FocusPack = .babyParenting

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 10) {
                            Image(systemName: "clock.badge.checkmark.fill")
                                .font(.title)
                                .foregroundStyle(palette.primary)
                            Text("Cadence")
                                .font(.largeTitle.bold())
                                .foregroundStyle(palette.onSurface)
                        }
                        Text("Rhythm-first routine & parenting tracking with smart dependencies and cross-device sync.")
                            .font(.subheadline)
                            .foregroundStyle(palette.onSurfaceVariant)
                    }
                    .padding(.top, 12)

                    Text("Pick a Starter Pack")
                        .font(.headline)
                        .foregroundStyle(palette.onSurface)

                    VStack(spacing: 12) {
                        ForEach(FocusPack.allCases) { pack in
                            let isSelected = selectedPack == pack
                            Button {
                                selectedPack = pack
                            } label: {
                                VStack(alignment: .leading, spacing: 8) {
                                    HStack(spacing: 12) {
                                        RoutineIconCircle(
                                            iconKey: pack.iconKey,
                                            colorArgb: CadenceTagPalette.colorArgb(at: pack.paletteIndex),
                                            size: 42
                                        )
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(pack.title)
                                                .font(.headline)
                                                .foregroundStyle(palette.onSurface)
                                            Text(pack.subtitle)
                                                .font(.caption)
                                                .foregroundStyle(palette.onSurfaceVariant)
                                                .multilineTextAlignment(.leading)
                                        }
                                        Spacer()
                                        Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                            .font(.title3)
                                            .foregroundStyle(isSelected ? palette.primary : palette.onSurfaceVariant)
                                    }

                                    FlowTagPreviewRow(items: pack.previewItems, palette: palette)
                                }
                                .padding(14)
                                .background(palette.cardSurface, in: RoundedRectangle(cornerRadius: 16))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 16)
                                        .stroke(isSelected ? palette.primary : palette.cardBorder, lineWidth: isSelected ? 2 : 1)
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    VStack(spacing: 10) {
                        Button {
                            store.applyStarterPack(selectedPack, skipSampleData: false)
                        } label: {
                            Text("Start with \(selectedPack.title)")
                                .font(.headline)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 14)
                                .background(palette.primary, in: RoundedRectangle(cornerRadius: 14))
                                .foregroundStyle(palette.onPrimary)
                        }

                        Button {
                            store.applyStarterPack(.workFocus, skipSampleData: true)
                        } label: {
                            Text("Start Empty Instead")
                                .font(.subheadline.weight(.medium))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .foregroundStyle(palette.onSurfaceVariant)
                        }
                    }
                    .padding(.top, 8)
                }
                .padding(20)
            }
            .background(palette.background.ignoresSafeArea())
        }
    }
}

private struct FlowTagPreviewRow: View {
    let items: [String]
    let palette: CadencePalette

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(items, id: \.self) { label in
                    Text(label)
                        .font(.caption2)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(palette.sectionSurface, in: Capsule())
                        .foregroundStyle(palette.onSurfaceVariant)
                }
            }
        }
    }
}
