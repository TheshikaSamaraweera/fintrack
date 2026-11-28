package com.fintrack.transactions;

import com.fintrack.shared.Money;

import java.util.UUID;

public record CategoryTotal(UUID categoryId, String name, String icon, Money amount, int count) {
}
