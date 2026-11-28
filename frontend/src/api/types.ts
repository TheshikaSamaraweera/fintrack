/**
 * API types. These mirror the backend DTOs; `npm run gen:api` regenerates `schema.d.ts`
 * from the running API's OpenAPI document, and the aliases below point into it.
 */
import type { components } from './schema';

type Schemas = components['schemas'];

export type AuthResponse = Schemas['AuthResponse'];
export type UserView = Schemas['UserView'];
export type ProfileResponse = Schemas['ProfileResponse'];
export type ProfileRequest = Schemas['ProfileRequest'];
export type WeekStart = NonNullable<ProfileRequest['weekStart']>;
