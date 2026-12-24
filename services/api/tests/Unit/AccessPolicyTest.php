<?php

namespace Tests\Unit;

use App\Domain\AccessPolicy;
use App\Domain\Totp;
use Carbon\CarbonImmutable;
use PHPUnit\Framework\TestCase;

/** The fixture's 13 access cases, checked against the same rules the phones use. */
class AccessPolicyTest extends TestCase
{
    public function test_fixture_access_cases(): void
    {
        $f = json_decode(file_get_contents(__DIR__.'/../../../../fixtures/test-month-2026-11.json'), true)['access_tests'];
        $first = CarbonImmutable::parse($f['first_save_utc']);
        $this->assertSame($f['free_until_exclusive'], AccessPolicy::freeUntil($first)->toIso8601ZuluString());
        $this->assertCount(13, $f['cases']);
        foreach ($f['cases'] as $case) {
            $d = AccessPolicy::decide(CarbonImmutable::parse($case['now_utc']), $first, $case['verified_store_state'], $case['valid_complimentary_scopes']);
            $actual = array_intersect_key($d, $case['expected']);
            ksort($actual);
            $expected = $case['expected'];
            ksort($expected);
            $this->assertSame($expected, $actual, $case['name']);
        }
    }

    public function test_registration_alone_does_not_start_the_clock(): void
    {
        $d = AccessPolicy::decide(CarbonImmutable::parse('2030-01-01T00:00:00Z'), null, 'none', []);
        $this->assertTrue($d['new_log']);
        $this->assertNull($d['free_until']);
    }

    public function test_totp_matches_rfc6238_vector(): void
    {
        // RFC 6238 SHA-1 secret "12345678901234567890" in base32; T=59 -> 94287082 (last 6 digits 287082).
        $this->assertSame('287082', Totp::code('GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ', 59));
        $this->assertTrue(Totp::verify('GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ', '287082', 59 + 30));
    }
}
