{
  description = "Linux x86_64 build, lint and test shell for klaviyo-android-sdk";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-26.05";

  outputs =
    { nixpkgs, ... }:
    let
      pkgs = nixpkgs.legacyPackages.x86_64-linux;
    in
    {
      devShells.x86_64-linux.default = pkgs.mkShellNoCC {
        packages = with pkgs; [
          curl
          unzip
        ];

        shellHook = ''
          export LC_ALL=C.UTF-8
          if [ -d /nix/repos ]; then
            export KLAVIYO_TOOLS_DIR=/nix/mage/tools
            export ANDROID_HOME=/nix/mage/tools/android-sdk
            export GRADLE_USER_HOME=/nix/mage/gradle
          fi
          export KLAVIYO_TOOLS_DIR="''${KLAVIYO_TOOLS_DIR:-$HOME/.cache/klaviyo-mobile-tools}"
          export ANDROID_HOME="''${ANDROID_HOME:-$KLAVIYO_TOOLS_DIR/android-sdk}"
          unset ANDROID_SDK_ROOT

          repo_root="$(git rev-parse --show-toplevel 2>/dev/null || pwd)"
          android_version() { sed -n "s/^version\.android\.$1=//p" "$repo_root/versions.properties"; }

          if bash ${./setup-android.sh} "platform-tools" "platforms;android-$(android_version compileSdk)" "build-tools;$(android_version buildTools)"; then
            export JAVA_HOME="$KLAVIYO_TOOLS_DIR/jdk"
            export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
          else
            export NIX_FLAKE_SHELLHOOK_FAILED=1
          fi
          unset -f android_version
        '';
      };
    };
}
