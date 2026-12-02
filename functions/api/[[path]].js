// Every /api/* request. All the logic is in library/src/api.mjs so the tests can run it without Cloudflare.
import { route } from '../../library/src/api.mjs';

export const onRequest = (context) => route(context.request, context.env);
