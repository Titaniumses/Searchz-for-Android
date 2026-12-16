// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "SearchHandoff",
    platforms: [.macOS(.v12)],
    products: [.executable(name: "SearchHandoff", targets: ["SearchHandoff"])],
    targets: [
        .executableTarget(name: "SearchHandoff"),
        .testTarget(name: "SearchHandoffTests", dependencies: ["SearchHandoff"])
    ]
)
