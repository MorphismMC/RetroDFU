{
  description = "RetroDFU development environment";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs =
    { nixpkgs, flake-utils, ... }:
    flake-utils.lib.eachDefaultSystem (
      system:
      let
        pkgs = nixpkgs.legacyPackages.${system};
      in
      {
        devShells.default = pkgs.mkShellNoCC {
          packages = [
            pkgs.jdk25
            pkgs.git
          ];

          env = {
            JAVA_HOME = pkgs.jdk25.home;
            JDK8_HOME = pkgs.jdk8.home;
            JDK25_HOME = pkgs.jdk25.home;
          };
        };
      }
    );
}
