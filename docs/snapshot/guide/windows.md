# Windows, popups and the host

## Secrets

On Windows, the Credential Manager shows the account name and a target that
encodes the service and account. A credential saved by an earlier Goldberry
version remains readable when its stored identity matches exactly. Use
`Keychain.delete(service, account)` to clear both the current credential and
any matching older copy.
