package provider

// SetNexoEmbeddedProvider is startup-only. The Android bridge supplies one
// already authorized provider in memory; do not discover desktop credentials
// and do not persist this provider via the upstream provider store.
var nexoEmbeddedProvider *Provider

func SetNexoEmbeddedProvider(p Provider) { nexoEmbeddedProvider = &p }
