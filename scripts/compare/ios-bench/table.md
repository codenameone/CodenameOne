Where Codename One is ahead (other / Codename One, above 1 is a win; under 5% left out):

- App size, device Release, unsigned (MB): Codename One 12.0 against Flutter 15.0 (1.25x)
- App size, device Release, unsigned (MB): Codename One 12.0 against React Native 14.3 (1.19x)
- .ipa-equivalent zip (MB): Codename One 4.6 against Flutter 6.3 (1.37x)
- Cold start to first frame, host marker (ms): Codename One 731.8 against SwiftUI 901.6 (1.23x)
- Physical footprint at idle (MB): Codename One 46.0 against React Native 74.0 (1.61x)
- Physical footprint after 50 filters (MB): Codename One 82.0 against React Native 111.0 (1.35x)

Where it is behind:

- App size, device Release, unsigned (MB): Codename One 12.0 against SwiftUI 0.3 (SwiftUI is 36.84x lower)
- .ipa-equivalent zip (MB): Codename One 4.6 against SwiftUI 0.0 (SwiftUI is 112.19x lower)
- Physical footprint after 50 filters (MB): Codename One 82.0 against SwiftUI 54.0 (SwiftUI is 1.52x lower)
- Application code (non-blank, non-comment, non-import lines): Codename One 78.0 against SwiftUI 50.0 (SwiftUI is 1.56x lower)
- Application code (non-blank, non-comment, non-import lines): Codename One 78.0 against Flutter 56.0 (Flutter is 1.39x lower)
- Application code (non-blank, non-comment, non-import lines): Codename One 78.0 against React Native 39.0 (React Native is 2.00x lower)

## Medians over interleaved rounds, (min-max)

| Metric | Codename One | SwiftUI | Flutter | React Native | SwiftUI / CN1 | Flutter / CN1 | React Native / CN1 |
|---|---|---|---|---|---|---|---|
| App size, device Release, unsigned (MB) | 12.0 | 0.3 | 15.0 | 14.3 | 0.03x | 1.25x | 1.19x |
| .ipa-equivalent zip (MB) | 4.6 | 0.0 | 6.3 | 4.8 | 0.01x | 1.37x | 1.04x |
| Cold start to first frame, host marker (ms) | 731.8 (716.3-744.0) | 901.6 (884.9-919.1) | n/a | 762.0 (749.4-776.3) | 1.23x | n/a | 1.04x |
| Physical footprint at idle (MB) | 46.0 (46.0-47.0) | 48.0 (48.0-50.0) | n/a | 74.0 (71.0-77.0) | 1.04x | n/a | 1.61x |
| Physical footprint after 50 filters (MB) | 82.0 (82.0-83.0) | 54.0 (51.0-55.0) | n/a | 111.0 (103.0-117.0) | 0.66x | n/a | 1.35x |
| Application code (non-blank, non-comment, non-import lines) | 78.0 | 50.0 | 56.0 | 39.0 | 0.64x | 0.72x | 0.50x |
