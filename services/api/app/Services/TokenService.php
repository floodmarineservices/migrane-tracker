<?php

namespace App\Services;

use App\Models\Device;
use App\Models\RefreshToken;
use App\Models\User;
use Illuminate\Support\Str;
use Laravel\Sanctum\PersonalAccessToken;

/**
 * Short-lived first-party access tokens plus per-device rotating refresh credentials.
 * Only hashes are stored. Reusing a spent refresh token revokes the whole family.
 */
class TokenService
{
    public const ACCESS_MINUTES = 15;

    public const REFRESH_DAYS = 60;

    public function issue(User $user, Device $device, ?string $family = null): array
    {
        $access = $user->createToken('device:'.$device->id, ['*'], now()->addMinutes(self::ACCESS_MINUTES));
        $refresh = Str::random(64);
        RefreshToken::create([
            'user_id' => $user->id,
            'device_id' => $device->id,
            'family' => $family ?? (string) Str::uuid(),
            'token_hash' => hash('sha256', $refresh),
            'expires_at' => now()->addDays(self::REFRESH_DAYS),
        ]);

        return [
            'account_id' => $user->id,
            'device_id' => $device->id,
            'device_generation' => $device->generation,
            'access_token' => $access->plainTextToken,
            'expires_in' => self::ACCESS_MINUTES * 60,
            'refresh_token' => $refresh,
        ];
    }

    /** @return array|null null when the token is unknown, expired, revoked or reused. */
    public function rotate(string $refresh): ?array
    {
        $row = RefreshToken::where('token_hash', hash('sha256', $refresh))->first();
        if (! $row) {
            return null;
        }
        if ($row->used_at || $row->revoked_at) {
            $this->revokeFamily($row->family);

            return null;
        }
        $device = Device::find($row->device_id);
        if ($row->expires_at->isPast() || ! $device || $device->revoked_at) {
            return null;
        }
        $row->update(['used_at' => now()]);

        return $this->issue(User::findOrFail($row->user_id), $device, $row->family);
    }

    public function revokeFamily(string $family): void
    {
        $rows = RefreshToken::where('family', $family)->get();
        RefreshToken::where('family', $family)->update(['revoked_at' => now()]);
        foreach ($rows->pluck('device_id')->unique() as $deviceId) {
            $this->revokeDeviceAccess($rows->first()->user_id, $deviceId);
        }
    }

    public function revokeDevice(Device $device): void
    {
        $device->update(['revoked_at' => now()]);
        RefreshToken::where('device_id', $device->id)->update(['revoked_at' => now()]);
        $this->revokeDeviceAccess($device->user_id, $device->id);
    }

    public function revokeAll(User $user): void
    {
        RefreshToken::where('user_id', $user->id)->update(['revoked_at' => now()]);
        $user->tokens()->delete();
    }

    private function revokeDeviceAccess(string $userId, string $deviceId): void
    {
        PersonalAccessToken::where('tokenable_id', $userId)->where('name', 'device:'.$deviceId)->delete();
    }
}
