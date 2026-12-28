# Security

## Report a problem

Please do not write about a security problem in a public issue.

Use **[Report a vulnerability](https://github.com/zenou101/larp-gps/security/advisories/new)** on the Security tab. Only the project's owner can read it. If GitHub does not
offer that button, open an issue that says only that you want to report something privately, without any details.

Helpful: the part and version, what an attacker could do, and the steps to show it. Leave out real locations, pairing codes and device numbers.

This is a free project looked after by one person, so there is no promised answer time and no reward.

## Versions

Only the newest release gets fixes. The iPhone app and Bridge are not released yet; report problems against `main`.

## What counts

- Another app or device can control a simulation, or read places, routes or history.
- Bridge answers someone who is not paired, shows or logs keys, or can be reached from outside the local network.
- An update notice can be made to lead somewhere other than this project's releases.
- A key, password or personal detail is in the repository or a download.

Not a security problem: that other apps can notice a simulated location. Android and Apple mark it, and Larp GPS does not hide it.

## Is my copy genuine?

Official downloads are only on the [releases page](https://github.com/zenou101/larp-gps/releases), each with its SHA-256. In PowerShell, `Get-FileHash file.apk` shows that of your file.
Anyone may publish their own version, and this project cannot check those.
