{
  pkgs ? import <nixpkgs> { },
  hledger ? import <nixpkgs> { },
  beancount3 ? false,
}:

let
  # Use the project's Wails version, not the one packaged by nixpkgs.
  wails = pkgs.writeShellScriptBin "wails" ''
    module=github.com/wailsapp/wails/v2
    version=$(${pkgs.go_1_26}/bin/go list -mod=readonly -m -f '{{.Version}}' "$module") || exit 1
    exec ${pkgs.go_1_26}/bin/go run "$module/cmd/wails@$version" "$@"
  '';
in
pkgs.mkShell {
  nativeBuildInputs = [
    pkgs.go_1_26
    wails
    pkgs.gotools
    pkgs.gopls
    pkgs.sqlite
    pkgs.nodejs_24
    pkgs.libuuid
    # pkgs.pkgsCross.mingwW64.buildPackages.gcc

    pkgs.python3Packages.mkdocs-material

    # test
    pkgs.ledger
    hledger.hledger
  ]
  ++ (
    if beancount3 then
      [
        pkgs.python3Packages.beancount
        pkgs.python3Packages.beanquery
      ]
    else
      [
        pkgs.python3Packages.beancount_2
      ]
  )
  ++ (pkgs.lib.optional pkgs.stdenv.hostPlatform.isLinux pkgs.pkg-config);

  buildInputs = pkgs.lib.optionals pkgs.stdenv.hostPlatform.isLinux [
    pkgs.gtk3
    pkgs.webkitgtk_4_1
  ];

  shellHook = ''
    export CGO_ENABLED=1
  '';

  env = {
    LD_LIBRARY_PATH = pkgs.lib.makeLibraryPath [ pkgs.libuuid ];
  };
}
