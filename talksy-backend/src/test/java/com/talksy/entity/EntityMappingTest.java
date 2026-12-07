package com.talksy.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EntityMappingTest {

    private static final Map<Class<?>, String> ENTITY_TABLE_MAP = Map.ofEntries(
            Map.entry(User.class, "users"),
            Map.entry(Workspace.class, "workspaces"),
            Map.entry(WorkspaceMembership.class, "workspace_memberships"),
            Map.entry(Channel.class, "channels"),
            Map.entry(ChannelMembership.class, "channel_memberships"),
            Map.entry(ChannelMessage.class, "channel_messages"),
            Map.entry(DirectConversation.class, "direct_conversations"),
            Map.entry(DirectConversationMembership.class, "direct_conversation_memberships"),
            Map.entry(DirectMessage.class, "direct_messages"),
            Map.entry(Task.class, "tasks"),
            Map.entry(Reminder.class, "reminders")
    );

    @Test
    void allElevenEntitiesHaveEntityAnnotationAndCorrectTableNames() {
        assertEquals(11, ENTITY_TABLE_MAP.size(), "Expected exactly 11 domain entities");

        for (Map.Entry<Class<?>, String> entry : ENTITY_TABLE_MAP.entrySet()) {
            Class<?> entityClass = entry.getKey();
            String expectedTableName = entry.getValue();

            assertTrue(entityClass.isAnnotationPresent(Entity.class),
                    entityClass.getSimpleName() + " must have @Entity annotation");

            Table tableAnn = entityClass.getAnnotation(Table.class);
            assertNotNull(tableAnn, entityClass.getSimpleName() + " must have @Table annotation");
            assertEquals(expectedTableName, tableAnn.name(),
                    entityClass.getSimpleName() + " table name mismatch with Flyway schema");
        }
    }

    @Test
    void allEntitiesHaveIdField() {
        for (Class<?> entityClass : ENTITY_TABLE_MAP.keySet()) {
            boolean hasId = false;
            for (var field : entityClass.getDeclaredFields()) {
                if (field.isAnnotationPresent(Id.class)) {
                    hasId = true;
                    assertEquals(Long.class, field.getType(),
                            entityClass.getSimpleName() + " primary key ID must be of type Long");
                    break;
                }
            }
            assertTrue(hasId, entityClass.getSimpleName() + " must declare an @Id primary key field");
        }
    }
}
