<?php

namespace App\Domain;

use Carbon\CarbonImmutable;

/**
 * Mirror of core/.../Access.kt. The server decision is authoritative; phones and watches apply the same
 * rules to a signed offline snapshot. Admin roles are deliberately independent of these benefits.
 */
final class AccessPolicy
{
    public const FREE_WINDOW_HOURS = 60 * 24;

    /** Verified store states that count as paid right now. A pending payment unlocks nothing. */
    public const PAID_STATES = ['active', 'cancelled_paid_through', 'grace'];

    public const STORE_STATES = ['none', 'pending', 'active', 'cancelled_paid_through', 'grace', 'hold', 'paused', 'expired', 'refunded', 'revoked'];

    public static function freeUntil(?CarbonImmutable $firstSaveAt): ?CarbonImmutable
    {
        return $firstSaveAt?->addHours(self::FREE_WINDOW_HOURS);
    }

    /**
     * @param  list<string>  $grantScopes  'log' and/or 'download'
     * @return array<string, mixed>
     */
    public static function decide(CarbonImmutable $now, ?CarbonImmutable $firstSaveAt, string $storeState, array $grantScopes, bool $isAdmin = false): array
    {
        $freeUntil = self::freeUntil($firstSaveAt);
        // Registration alone does not start the clock.
        $inFree = $freeUntil === null || $now->lt($freeUntil);
        $paid = in_array($storeState, self::PAID_STATES, true);
        $logGrant = in_array('log', $grantScopes, true);
        $downloadGrant = in_array('download', $grantScopes, true);
        $download = $paid || $downloadGrant;

        return [
            'new_log' => $inFree || $paid || $logGrant,
            'download_pdf' => $download,
            'download_csv' => $download,
            'read_existing' => true,
            'close_active' => true,
            'personal_data_request' => true,
            'admin' => $isAdmin,
            'free_until' => $freeUntil?->toIso8601ZuluString(),
            'source' => match (true) {
                $paid => 'subscription',
                $logGrant || $downloadGrant => 'complimentary',
                $inFree => 'free_window',
                default => 'none',
            },
        ];
    }
}
