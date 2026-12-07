package dev.sumitpaudel.bank.account;

import java.util.UUID;

import org.springframework.data.repository.Repository;

interface DepositRepository extends Repository<Deposit, UUID> {

    Deposit save(Deposit deposit);
}
