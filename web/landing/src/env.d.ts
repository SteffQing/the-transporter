/// <reference types="astro/client" />

interface ImportMetaEnv {
  /** The API the shared trip page asks. Public: it ends up in the page. */
  readonly PUBLIC_API_URL?: string;
}
